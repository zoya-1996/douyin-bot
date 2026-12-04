package com.livehelper.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.livehelper.app.core.DouyinLauncher
import com.livehelper.app.core.Humanizer
import com.livehelper.app.core.LikeSpot
import com.livehelper.app.core.LiveDriver
import com.livehelper.app.core.SendResult
import com.livehelper.app.data.RoomInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlin.math.abs

/**
 * 抖音直播间里的全部界面操作。
 *
 * 抖音的控件 id 是混淆的、每个版本都会变，所以这里一律按「屏幕上看得见的文字 + 位置」来找控件：
 * 底部的「说点什么…」入口、弹出的输入框、「发送」按钮。找不到时会把候选节点打到 logcat
 * （tag: LiveHelper），方便针对新版本调整关键字。
 */
class DouyinUi(private val service: AccessibilityService) : LiveDriver {

    private val gestures = Gestures(service)
    private val uiLock = Mutex()
    private var lastDumpAt = 0L

    /** 上一次点赞落在哪。下一次落在它附近：人点赞时手指不会满屏幕乱跳。 */
    private var likeSpot: LikeSpot.Spot? = null

    /** 方案里选的点赞位置（最近一次点赞时用的）。别的需要「点一下画面」的地方也落在这一带。 */
    private var likeCenter: LikeSpot.Spot = LikeSpot.DEFAULT

    /** 上一次点赞是在哪个窗口上、什么时候点的，用来发现「这一下点出了弹窗」。 */
    private var likedWindowId = -1
    private var likedAt = 0L

    /** 被点赞点出来的那个弹窗。它还在前台的时候不再点。 */
    private var popupWindowId = -1

    /**
     * 直播间（[LIVE_ACTIVITY_HINT]）所在的窗口。按窗口记，而不是只看「最近切到前台的是谁」：
     * 发评论时弹出的输入面板是另一个窗口，面板收起后系统通常不会再报一次「直播间回到前台」，
     * 只看最近一次的话，发完第一条评论就再也认不出直播间了，评论和点赞会一起停住。
     */
    private val liveWindows = LinkedHashSet<Int>()

    /** 上一次点赞没点成的原因，点成了就清空。 */
    @Volatile
    private var lastLikeProblem: String? = null

    /** 抖音最近一次切到前台的窗口类名，由 [onWindowState] 更新。 */
    @Volatile
    var lastWindowClass: String = ""
        private set

    /** 无障碍事件：抖音的某个窗口切到了前台（打开了页面、弹出了面板等）。 */
    fun onWindowState(windowId: Int, className: String) {
        lastWindowClass = className
        if (windowId < 0 || !className.contains(LIVE_ACTIVITY_HINT)) return
        synchronized(liveWindows) {
            liveWindows += windowId
            // 关掉的页面窗口号不会再出现，只留最近几个就够了
            while (liveWindows.size > MAX_LIVE_WINDOWS) liveWindows.remove(liveWindows.first())
        }
    }

    private fun isLiveActivityWindow(root: AccessibilityNodeInfo): Boolean =
        synchronized(liveWindows) { root.windowId in liveWindows }

    /** 正在执行评论 / 点赞手势，此时界面状态是我们自己造成的，监控应当跳过。 */
    val isBusy: Boolean get() = uiLock.isLocked

    data class Snapshot(val inDouyin: Boolean, val liveReady: Boolean)

    fun snapshot(): Snapshot {
        val root = activeRoot() ?: return Snapshot(inDouyin = false, liveReady = false)
        return Snapshot(inDouyin = true, liveReady = isLiveSurface(root))
    }

    fun liveEnded(): Boolean {
        val root = activeRoot() ?: return false
        return ENDED_MARKERS.any { marker -> root.findByText(marker).any { it.isVisibleToUser } }
    }

    // ------------------------------------------------------------------ LiveDriver

    override fun isLiveReady(): Boolean {
        val root = activeRoot() ?: return false
        return isLiveSurface(root)
    }

    override fun notReadyReason(): String? {
        val root = activeRoot() ?: return "抖音不在前台"
        return liveProblem(root)
    }

    override fun likeProblem(): String? = lastLikeProblem

    override fun readRoomInfo(): RoomInfo {
        val root = activeRoot() ?: return RoomInfo()
        val screen = root.screenBounds()
        if (screen.isEmpty) return RoomInfo()

        val hostBottom = screen.top + screen.height() * 0.16f
        val hostRight = screen.left + screen.width() * 0.55f
        val chatTop = screen.top + screen.height() * 0.45f
        val chatBottom = screen.top + screen.height() * 0.90f
        val chatLeftMax = screen.left + screen.width() * 0.25f

        val card = findProductCard(root, screen)
        var host = ""
        var hostRect: Rect? = null
        val chat = ArrayList<Pair<Int, String>>()

        root.forEachNode { node ->
            val text = node.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() && node.isVisibleToUser) {
                val rect = node.screenBounds()
                if (rect.top < hostBottom && rect.left < hostRight && looksLikeHostName(text)) {
                    val current = hostRect
                    if (current == null || rect.top < current.top || (rect.top == current.top && rect.left < current.left)) {
                        host = text
                        hostRect = rect
                    }
                } else if (
                    rect.exactCenterY() > chatTop && rect.exactCenterY() < chatBottom &&
                    rect.left < chatLeftMax && text.length in 2..80 &&
                    ENTRY_KEYWORDS.none { text.contains(it) } &&
                    card?.rect?.contains(rect) != true
                ) {
                    chat += rect.top to text.replace('\n', ' ').take(80)
                }
            }
            false
        }
        val recent = chat.sortedBy { it.first }.map { it.second }.distinct().takeLast(12)
        return RoomInfo(host = host, recentChat = recent, product = card?.text.orEmpty())
    }

    private class ProductCard(val rect: Rect, val text: String)

    /**
     * 带货直播间里标着「讲解中」的商品小卡片。从这个标记往上找包住整张卡片的容器，
     * 再从卡片里取最长的一行当标题、带 ¥ 的当价格。
     */
    private fun findProductCard(root: AccessibilityNodeInfo, screen: Rect): ProductCard? {
        val marker = PRODUCT_MARKERS.asSequence()
            .flatMap { keyword -> root.findByText(keyword).asSequence() }
            .firstOrNull { node ->
                node.isVisibleToUser && node.labels().any { label ->
                    label.length <= 8 && PRODUCT_MARKERS.any { label.contains(it) }
                }
            } ?: return null

        var container = marker
        var cursor = marker.parent
        var depth = 0
        while (cursor != null && depth < 5) {
            val rect = cursor.screenBounds()
            if (rect.width() > screen.width() * 0.7f || rect.height() > screen.height() * 0.35f) break
            container = cursor
            cursor = cursor.parent
            depth++
        }

        val texts = ArrayList<String>()
        container.forEachNode(limit = 80) { node ->
            if (node.isVisibleToUser) texts += node.labels().map { it.replace('\n', ' ') }
            false
        }
        val price = PRICE_PATTERN.find(texts.joinToString(" "))?.value?.replace(" ", "")
        val title = texts.asSequence()
            .filter { text ->
                text.length >= 4 &&
                    !text.contains('¥') && !text.contains('￥') &&
                    !NUMBER_LIKE.matches(text) &&
                    PRODUCT_MARKERS.none { text.contains(it) } &&
                    PRODUCT_NOISE.none { text.contains(it) }
            }
            .maxByOrNull { it.length }
            .orEmpty()
            .take(40)
        val text = when {
            title.isEmpty() -> ""
            price == null -> title
            else -> "$title（$price）"
        }
        return ProductCard(container.screenBounds(), text)
    }

    override suspend fun doubleTapLike(around: LikeSpot.Spot): Boolean =
        likeAt(around) { screen ->
            val previous = likeSpot
            val spot = if (previous == null) LikeSpot.fresh(around) else LikeSpot.wander(around, previous)
            likeSpot = spot
            gestures.doubleTap(screen.left + screen.width() * spot.x, screen.top + screen.height() * spot.y)
        }

    override suspend fun tapLikes(first: Boolean, gapsMs: List<Long>, around: LikeSpot.Spot): Boolean =
        likeAt(around) { screen ->
            val points = List(gapsMs.size + 1) { index ->
                val previous = likeSpot
                val spot = when {
                    previous == null -> LikeSpot.fresh(around)
                    first && index == 0 -> LikeSpot.wander(around, previous)
                    else -> LikeSpot.near(around, previous)
                }
                likeSpot = spot
                (screen.left + screen.width() * spot.x) to (screen.top + screen.height() * spot.y)
            }
            gestures.taps(points, gapsMs)
        }

    override fun likeOpenedPopup(): Boolean {
        // 锁被占着说明正在发评论，这时换了窗口是我们自己打开的输入面板
        if (uiLock.isLocked) return false
        val root = activeRoot() ?: return false
        return windowChangedSinceLike(root)
    }

    /**
     * 在直播画面上点赞（一次双击，或连点里的一小段）。每次都重新确认：没在发评论、抖音在前台、
     * 眼前确实是直播间，而且上一次没有点出弹窗。连点到一半人离开了直播间，下一段就会停住，不会点到别的页面上。
     * 点不成时把原因记在 [likeProblem] 里。
     */
    private suspend fun likeAt(around: LikeSpot.Spot, gesture: suspend (screen: Rect) -> Boolean): Boolean {
        if (!uiLock.tryLock()) {
            lastLikeProblem = "正在发评论"
            return false
        }
        try {
            val root = activeRoot()
            val screen = root?.screenBounds()
            val problem = when {
                root == null || screen == null || screen.isEmpty -> "抖音不在前台"
                // 上一次点出了弹窗，或者那个弹窗还开着：不能再往上点
                windowChangedSinceLike(root) || popupStillOpen(root) -> "点赞点出的弹窗还开着"
                else -> liveProblem(root)
            }
            if (root == null || screen == null || problem != null) {
                lastLikeProblem = problem
                return false
            }
            likeCenter = around
            val done = gesture(screen)
            if (done) {
                likedWindowId = root.windowId
                likedAt = SystemClock.elapsedRealtime()
                lastLikeProblem = null
            } else {
                lastLikeProblem = "手势没有点下去（有人在碰屏幕，或者系统没让点）"
            }
            return done
        } finally {
            uiLock.unlock()
        }
    }

    /**
     * 刚点完赞，前台就换成了抖音的另一个窗口：是那一下点出来的弹窗。
     * 只认点完之后很短的一段时间，免得把用户自己随后打开的面板也算进来；有输入框拿着焦点的不算。
     */
    private fun windowChangedSinceLike(root: AccessibilityNodeInfo): Boolean {
        if (likedAt == 0L || SystemClock.elapsedRealtime() - likedAt > POPUP_WITHIN_MS) return false
        if (root.windowId == likedWindowId) return false
        if (focusedEditable() != null) return false
        if (isLiveWindow(root)) return false
        popupWindowId = root.windowId
        return true
    }

    /** 眼前还是刚才点出来的那个弹窗。 */
    private fun popupStillOpen(root: AccessibilityNodeInfo): Boolean {
        if (root.windowId != popupWindowId) return false
        // 万一把直播间自己认成了弹窗，这里纠正过来，不然点赞会被永远拦住
        if (isLiveWindow(root)) {
            popupWindowId = -1
            return false
        }
        return true
    }

    /** 这个窗口是直播间本身，不是弹窗：它是直播间页面的窗口，或者上面看得到评论入口。 */
    private fun isLiveWindow(root: AccessibilityNodeInfo): Boolean =
        isLiveActivityWindow(root) || findEntry(root, deep = false) != null

    override suspend fun sendComment(text: String): SendResult {
        uiLock.lock()
        try {
            return sendLocked(text)
        } finally {
            uiLock.unlock()
        }
    }

    // ------------------------------------------------------------------ 发评论

    private suspend fun sendLocked(text: String): SendResult {
        val root = activeRoot() ?: return SendResult.Failed("抖音不在前台")

        val open = anyEditable()
        val edit: AccessibilityNodeInfo = when {
            open == null -> {
                val entry = findEntry(root, deep = true)
                if (entry == null) {
                    dumpForDebug(root, "未找到评论入口")
                    return SendResult.Failed("未找到评论输入框")
                }
                delay(Humanizer.humanDelayMs(150, 400))
                if (!click(entry)) return SendResult.Failed("点击评论输入框失败")
                poll(PANEL_TIMEOUT_MS) { focusedEditable() }
                    ?: anyEditable()
                    ?: return SendResult.Failed("评论输入面板未弹出")
            }
            !open.isFocused -> {
                click(open)
                poll(1500) { focusedEditable() } ?: open
            }
            else -> open
        }

        delay(Humanizer.humanDelayMs(200, 450))
        if (!setText(edit, text)) {
            dismissInput()
            return SendResult.Failed("写入评论内容失败")
        }
        delay(Humanizer.humanDelayMs(350, 700))

        if (!clickSend(edit)) {
            activeRoot()?.let { dumpForDebug(it, "未找到发送按钮") }
            setText(edit, "")
            dismissInput()
            return SendResult.Failed("未找到发送按钮")
        }

        val cleared = poll(CONFIRM_TIMEOUT_MS) { if (inputCleared(text)) true else null } ?: false
        if (!cleared) setText(edit, "")
        dismissInput()
        return if (cleared) SendResult.Sent else SendResult.Failed("评论未发出，可能被限制或发送过快")
    }

    /** 输入面板已经收起，或输入框里不再是我们写进去的内容，就认为发出去了。 */
    private fun inputCleared(sent: String): Boolean {
        val edit = focusedEditable() ?: anyEditable() ?: return true
        edit.refresh()
        if (edit.isShowingHintText) return true
        val current = edit.text?.toString().orEmpty()
        return current.isEmpty() || current != sent
    }

    private fun setText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        if (text.isEmpty()) return false
        // 个别自定义输入框不支持直接写入，退回到粘贴
        return try {
            val clipboard = service.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("comment", text))
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun clickSend(edit: AccessibilityNodeInfo): Boolean {
        val editRect = edit.screenBounds()

        // 1. 文字或描述正好是「发送」的控件，取离输入框最近的那个
        val labelled = ArrayList<AccessibilityNodeInfo>()
        for (root in roots()) {
            for (label in SEND_LABELS) {
                for (node in root.findByText(label)) {
                    if (!node.isVisibleToUser || !node.isEnabled) continue
                    val own = node.text?.toString()?.trim().orEmpty()
                    val desc = node.contentDescription?.toString()?.trim().orEmpty()
                    if (own in SEND_LABELS || desc in SEND_LABELS) labelled += node
                }
            }
        }
        val nearest = labelled.minByOrNull { abs(it.screenBounds().exactCenterY() - editRect.exactCenterY()) }
        if (nearest != null && click(nearest)) return true

        // 2. 键盘上的发送 / 回车动作
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            edit.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        ) {
            return true
        }

        // 3. 输入框同一行最右侧的可点击控件
        var rightmost: AccessibilityNodeInfo? = null
        var rightEdge = editRect.right - 1
        val slack = editRect.height() * 0.5f
        for (root in roots()) {
            root.forEachNode { node ->
                if (node.isClickable && node.isEnabled && node.isVisibleToUser && !node.isEditable) {
                    val rect = node.screenBounds()
                    val sameRow = rect.exactCenterY() > editRect.top - slack &&
                        rect.exactCenterY() < editRect.bottom + slack
                    if (sameRow && rect.left >= editRect.right - 8 && rect.right > rightEdge &&
                        rect.width() < editRect.width()
                    ) {
                        rightmost = node
                        rightEdge = rect.right
                    }
                }
                false
            }
        }
        val fallback = rightmost
        return fallback != null && click(fallback)
    }

    /**
     * 收起输入面板：先点一下面板上方的画面，实在不行再按一次返回。
     * 只认「有输入框拿着焦点」这一种情况 —— 直播间里若常驻着一个没聚焦的输入框，不能把它当成面板还开着。
     */
    private suspend fun dismissInput() {
        delay(Humanizer.humanDelayMs(250, 450))
        if (focusedEditable() == null) return
        val screen = activeRoot()?.screenBounds()
        if (screen != null && !screen.isEmpty) {
            // 和点赞落在同一带：连麦时点到别人的画面会弹出对方的资料卡
            val spot = LikeSpot.fresh(likeCenter)
            gestures.tap(screen.left + screen.width() * spot.x, screen.top + screen.height() * spot.y)
            delay(450)
        }
        // 返回键在直播间里等于退出，所以按之前再确认一次面板确实还开着
        if (focusedEditable() != null) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            delay(350)
        }
    }

    // ------------------------------------------------------------------ 找控件

    private fun activeRoot(): AccessibilityNodeInfo? {
        val root = try {
            service.rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return null
        return if (DouyinLauncher.isDouyin(root.packageName)) root else null
    }

    /** 抖音在前台时它的所有窗口：当前窗口排第一，其余是弹出的面板 / 对话框。 */
    private fun roots(): List<AccessibilityNodeInfo> {
        val active = activeRoot() ?: return emptyList()
        val all = arrayListOf(active)
        try {
            for (window in service.windows) {
                val root = window.root ?: continue
                if (DouyinLauncher.isDouyin(root.packageName) && all.none { it == root }) all += root
            }
        } catch (_: Exception) {
            // 取不到窗口列表时只用当前窗口
        }
        return all
    }

    private fun isLiveSurface(root: AccessibilityNodeInfo): Boolean = liveProblem(root) == null

    /** 眼前为什么不算可以操作的直播间；可以操作时返回 null。 */
    private fun liveProblem(root: AccessibilityNodeInfo): String? {
        // 有输入框拿着焦点，说明输入面板开着（可能是用户自己在打字），这时不去碰画面
        if (focusedEditable() != null) return "评论输入框开着"
        val window = lastWindowClass
        // 最近切到前台的就是直播间页面（原来的判断，留着：个别系统上事件里的窗口号对不上）
        if (window.contains(LIVE_ACTIVITY_HINT)) return null
        if (isLiveActivityWindow(root) || findEntry(root, deep = false) != null) return null
        val name = window.substringAfterLast('.').ifEmpty { "未知" }
        return "眼前不是直播间，或者被弹窗挡住了（当前窗口：$name）"
    }

    /**
     * 直播间底部的评论入口。[deep] 为 false 时只走系统的按文字查找（一次调用，开销小），
     * 为 true 时查不到会再完整遍历一遍，把只有占位提示的输入框也算进来。
     */
    private fun findEntry(root: AccessibilityNodeInfo, deep: Boolean): AccessibilityNodeInfo? {
        val screen = root.screenBounds()
        if (screen.isEmpty) return null
        val minCenterY = screen.top + screen.height() * 0.5f

        fun qualifies(node: AccessibilityNodeInfo): Boolean {
            if (!node.isVisibleToUser) return false
            val rect = node.screenBounds()
            if (rect.isEmpty || rect.exactCenterY() < minCenterY) return false
            return node.labels().any { label ->
                label.length <= ENTRY_MAX_LENGTH && ENTRY_KEYWORDS.any { label.contains(it) }
            }
        }

        val candidates = ArrayList<AccessibilityNodeInfo>()
        for (keyword in ENTRY_KEYWORDS) {
            candidates += root.findByText(keyword).filter(::qualifies)
            if (candidates.isNotEmpty()) break
        }
        if (candidates.isEmpty() && deep) {
            root.forEachNode { node ->
                if (qualifies(node)) candidates += node
                false
            }
        }
        return candidates.maxByOrNull { it.screenBounds().exactCenterY() }
    }

    private fun focusedEditable(): AccessibilityNodeInfo? {
        val focused = try {
            service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        } catch (_: Exception) {
            null
        } ?: return null
        val usable = focused.isEditable && focused.isVisibleToUser && DouyinLauncher.isDouyin(focused.packageName)
        return if (usable) focused else null
    }

    private fun anyEditable(): AccessibilityNodeInfo? {
        focusedEditable()?.let { return it }
        for (root in roots()) {
            var found: AccessibilityNodeInfo? = null
            root.forEachNode { node ->
                if (node.isEditable && node.isVisibleToUser) {
                    found = node
                    true
                } else {
                    false
                }
            }
            found?.let { return it }
        }
        return null
    }

    /** 控件自己能点就直接点；否则点紧贴着它的可点击父级；都不行就在它中心落一次真实触摸。 */
    private suspend fun click(node: AccessibilityNodeInfo): Boolean {
        val target = clickableTarget(node)
        if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val rect = node.screenBounds()
        if (rect.isEmpty) return false
        return gestures.tap(
            rect.exactCenterX() + Humanizer.jitter(rect.width() * 0.15f),
            rect.exactCenterY() + Humanizer.jitter(rect.height() * 0.15f),
        )
    }

    private fun clickableTarget(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isClickable) return node
        val own = node.screenBounds()
        val ownArea = (own.width().toLong() * own.height()).coerceAtLeast(1L)
        var parent = node.parent
        var depth = 0
        while (parent != null && depth < 3) {
            if (parent.isClickable) {
                val rect = parent.screenBounds()
                val area = rect.width().toLong() * rect.height()
                return if (area <= ownArea * 6) parent else null
            }
            parent = parent.parent
            depth++
        }
        return null
    }

    private fun looksLikeHostName(text: String): Boolean =
        text.length in 2..24 &&
            !NUMBER_LIKE.matches(text) &&
            HOST_NOISE.none { text.contains(it) }

    private suspend fun <T : Any> poll(timeoutMs: Long, stepMs: Long = 200, probe: () -> T?): T? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            probe()?.let { return it }
            if (SystemClock.elapsedRealtime() >= deadline) return null
            delay(stepMs)
        }
    }

    /** 把带文字的节点打到 logcat，最多每 30 秒一次。 */
    private fun dumpForDebug(root: AccessibilityNodeInfo, reason: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDumpAt < 30_000) return
        lastDumpAt = now
        Log.w(TAG, "$reason，窗口=$lastWindowClass，以下是当前可见的带文字节点：")
        var printed = 0
        for (window in roots().ifEmpty { listOf(root) }) {
            window.forEachNode { node ->
                val labels = node.labels()
                if (labels.isNotEmpty() && node.isVisibleToUser) {
                    val type = node.className?.toString()?.substringAfterLast('.').orEmpty()
                    Log.w(
                        TAG,
                        "  $type ${node.viewIdResourceName.orEmpty()} ${labels.joinToString(" / ").take(40)} " +
                            "${node.screenBounds().toShortString()} click=${node.isClickable} edit=${node.isEditable}",
                    )
                    printed++
                }
                printed >= 160
            }
        }
    }

    companion object {
        private const val TAG = "LiveHelper"
        private const val LIVE_ACTIVITY_HINT = "LivePlayActivity"
        private const val MAX_LIVE_WINDOWS = 8
        private const val PANEL_TIMEOUT_MS = 3500L
        private const val CONFIRM_TIMEOUT_MS = 2500L

        /** 点完赞之后这么长时间内换了窗口，才算是那一下点出来的。 */
        private const val POPUP_WITHIN_MS = 1200L
        private const val ENTRY_MAX_LENGTH = 16

        /** 直播间底部评论入口上可能出现的文字。 */
        private val ENTRY_KEYWORDS = listOf("说点什么", "说点啥", "聊点什么", "和主播聊", "跟主播聊", "发条评论", "发个评论")
        private val SEND_LABELS = setOf("发送", "发 送", "发送评论", "Send")
        private val ENDED_MARKERS = listOf("直播已结束", "直播已经结束")
        private val PRODUCT_MARKERS = listOf("讲解中", "正在讲解")
        private val PRODUCT_NOISE = listOf("购买", "抢购", "去看看", "已售", "库存", "优惠券", "券后", "到手")
        private val PRICE_PATTERN = Regex("[¥￥]\\s*\\d+(?:\\.\\d+)?")

        private val NUMBER_LIKE = Regex("^[\\d.,:+\\s]+[万亿wWkK+人]*$")
        private val HOST_NOISE = listOf(
            "关注", "点赞", "本场", "在线", "人气", "小时榜", "榜", "带货", "粉丝团", "直播", "更多", "观众", "热度",
        )
    }
}
