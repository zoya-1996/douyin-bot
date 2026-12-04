package com.livehelper.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.livehelper.app.core.CommentEngine
import com.livehelper.app.core.DouyinLauncher
import com.livehelper.app.core.LicenseKey
import com.livehelper.app.core.LicenseResult
import com.livehelper.app.core.LikeSpot
import com.livehelper.app.core.PromptTemplate
import com.livehelper.app.core.SessionStart
import com.livehelper.app.data.AppGraph
import com.livehelper.app.data.CommentMode
import com.livehelper.app.data.EventKind
import com.livehelper.app.data.LikeStyle
import com.livehelper.app.data.LogEvent
import com.livehelper.app.data.PlanConfig
import com.livehelper.app.data.RuntimeState
import com.livehelper.app.data.Totals
import com.livehelper.app.service.AccessibilitySetup
import com.livehelper.app.service.AudioCaptureService
import com.livehelper.app.service.KeepAliveService
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 方案页上正在编辑、尚未保存的内容。数字先按文本存，保存时再校验。 */
data class PlanDraft(
    val mode: CommentMode,
    val interval: String,
    val words: String,
    val prompt: String,
    val apiKey: String,
    val likeMin: String,
    val likeMax: String,
    val autoLike: Boolean,
    val likeStyle: LikeStyle,
    val burstMin: String,
    val burstMax: String,
    val likeX: Float,
    val likeY: Float,
    val roomLink: String,
    val audioContext: Boolean,
) {
    companion object {
        fun from(config: PlanConfig) = PlanDraft(
            mode = config.mode,
            interval = config.intervalSec.toString(),
            words = config.words,
            prompt = config.prompt,
            apiKey = config.apiKey,
            likeMin = config.likeMin.toString(),
            likeMax = config.likeMax.toString(),
            autoLike = config.autoLike,
            likeStyle = config.likeStyle,
            burstMin = config.burstMin.toString(),
            burstMax = config.burstMax.toString(),
            likeX = config.likeX,
            likeY = config.likeY,
            roomLink = config.roomLink,
            audioContext = config.audioContext,
        )
    }
}

data class Notice(val text: String, val isError: Boolean = false)

/** 用户刚同意的录屏授权，拿它才能开始收听直播声音。 */
class CaptureGrant(val resultCode: Int, val data: Intent)

/** 点「开始」的结果。 */
enum class StartOutcome {
    /** 互动已打开，人已经被带去抖音。 */
    STARTED,

    /** 还没开无障碍服务，得先去工作台开启。 */
    NEEDS_SERVICE,

    /** 别的原因没开始成，原因已经显示在页面上。 */
    BLOCKED,
}

enum class LogFilter(val label: String, val kind: EventKind?) {
    ALL("全部", null),
    COMMENT("评论", EventKind.COMMENT),
    LIKE("点赞", EventKind.LIKE),
    SYSTEM("系统", EventKind.SYSTEM),
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = AppGraph.get(application)

    val config: StateFlow<PlanConfig> = graph.config.state
    val runtime: StateFlow<RuntimeState> = graph.runtime.state
    val events: StateFlow<List<LogEvent>> = graph.events.state
    val totals: StateFlow<Totals> = graph.stats.state

    /** 正在收听直播声音（给 AI 评论做参考）。 */
    val listening: StateFlow<Boolean> = graph.audio.listening

    /** 收听着，但进直播间后一直没录到声音。 */
    val audioSilent: StateFlow<Boolean> = graph.audio.silent

    var draft by mutableStateOf(PlanDraft.from(config.value))
        private set
    var planNotice by mutableStateOf<Notice?>(null)
        private set
    var deskNotice by mutableStateOf<Notice?>(null)
        private set
    var logFilter by mutableStateOf(LogFilter.ALL)

    /** 方案里的直播间链接改过，还没用它进过抖音。已经停在某个直播间时，只有这种情况才按链接跳走。 */
    var roomLinkChanged by mutableStateOf(false)
        private set

    // ------------------------------------------------------------ 授权密钥

    /** 已通过授权：验证过保存的密钥仍然有效才算。没通过时整个界面被解锁页挡住。 */
    var unlocked by mutableStateOf(verifyStoredKey())
        private set

    /** 解锁页上的提示（密钥错了的原因）。 */
    var unlockNotice by mutableStateOf<String?>(null)
        private set

    /** 本机设备号，显示在解锁页，用户发给管理者来换取绑定本机的密钥。 */
    val deviceCode: String = graph.deviceCode

    private fun verifyStoredKey(): Boolean =
        graph.licenseStore.key.isNotBlank() &&
            graph.license.check(graph.licenseStore.key, graph.deviceTag) is LicenseResult.Valid

    /** 输入密钥点「进入」。对了就记住并进入，错了把原因显示出来。 */
    fun submitKey(raw: String) {
        when (val result = graph.license.check(raw, graph.deviceTag)) {
            is LicenseResult.Valid -> {
                graph.licenseStore.key = LicenseKey.normalize(raw)
                unlockNotice = null
                unlocked = true
            }
            is LicenseResult.Invalid -> unlockNotice = result.reason
        }
    }

    fun clearUnlockNotice() {
        if (unlockNotice != null) unlockNotice = null
    }

    init {
        // 互动一打开就挂上常驻通知，免得去了抖音之后本应用在后台被系统暂停。开关只会在这个界面上
        // 被打开，这时应用在前台，系统才允许启动前台服务；互动关掉后服务会自己退出
        viewModelScope.launch {
            runtime.map { it.commentEnabled || it.likeEnabled }.distinctUntilChanged().collect { armed ->
                if (armed) KeepAliveService.start(getApplication())
            }
        }
    }

    // ------------------------------------------------------------ 开始一场

    /**
     * 「开始」：按方案打开自动评论（方案里开了的话还有自动点赞），然后进抖音。
     * 方案页的「保存并开始」和工作台的「开始」做的都是这件事。
     *
     * 开关只管这一场：直播结束、服务断开、应用重启后都会自己关掉，所以每一场都要点一次开始，
     * 不会在用户平时自己看直播时悄悄发评论。
     *
     * @param origin 从哪个页面点的，结果就提示在哪个页面
     * @param capture 用户刚同意的录屏授权，有它就同时开始收听直播声音
     * @param captureDenied 没拿到授权的原因；照常开始，只是不参考主播语音
     */
    fun startSession(origin: Tab, capture: CaptureGrant? = null, captureDenied: String? = null): StartOutcome {
        val app = getApplication<Application>()
        if (!runtime.value.serviceConnected) {
            // 开启的入口在工作台，所以提示也放在那里
            deskNotice = Notice("请先开启无障碍服务，再点「开始」。", isError = true)
            return StartOutcome.NEEDS_SERVICE
        }
        val plan = config.value
        val problem = CommentEngine.configProblem(plan)
            ?: "没有找到抖音，请先安装抖音 App".takeIf { DouyinLauncher.installedPackage(app) == null }
        if (problem != null) {
            showNotice(origin, Notice("$problem。", isError = true))
            return StartOutcome.BLOCKED
        }

        // 按方案来：评论一定开，点赞看方案里的开关（之前在工作台手动开过的也以方案为准）
        val before = runtime.value
        graph.runtime.update { it.copy(commentEnabled = true, likeEnabled = plan.autoLike) }
        if (!before.commentEnabled) graph.events.system("自动评论已开启")
        if (before.likeEnabled != plan.autoLike) {
            graph.events.system("自动点赞" + if (plan.autoLike) "已开启" else "已暂停")
        }

        val audioNote = when {
            capture != null && !startListening(capture) -> "无法开始收听直播声音，这次的评论不会参考主播语音"
            captureDenied != null -> "$captureDenied，这次的评论不会参考主播语音"
            else -> null
        }
        // 人马上就去抖音了，页面上的提示不一定看得到，记录里也留一笔
        if (audioNote != null) graph.events.system(audioNote)

        if (!openDouyinFor(plan)) {
            showNotice(origin, Notice("互动已开启，但没能打开抖音，请手动打开抖音并进入直播间。", isError = true))
            return StartOutcome.BLOCKED
        }
        deskNotice = null
        if (audioNote != null) showNotice(origin, Notice("$audioNote。"))
        return StartOutcome.STARTED
    }

    private fun showNotice(origin: Tab, notice: Notice) {
        if (origin == Tab.PLAN) planNotice = notice else deskNotice = notice
    }

    /** 把人带去抖音：该按链接跳就跳进直播间（见 [SessionStart.jumpsToLink]），否则只把抖音切到前台。 */
    private fun openDouyinFor(plan: PlanConfig): Boolean {
        val jump = SessionStart.jumpsToLink(plan.roomLink, runtime.value.roomAttached, roomLinkChanged)
        val opened = DouyinLauncher.open(getApplication<Application>(), if (jump) plan.roomLink else "")
        if (opened) roomLinkChanged = false
        return opened
    }

    /** 用刚拿到的录屏授权开始收听直播声音；启动不了时返回 false。 */
    private fun startListening(grant: CaptureGrant): Boolean {
        val app = getApplication<Application>()
        return runCatching {
            ContextCompat.startForegroundService(
                app,
                AudioCaptureService.listenIntent(app, grant.resultCode, grant.data),
            )
        }.isSuccess
    }

    // ------------------------------------------------------------ 工作台

    fun setCommentEnabled(enabled: Boolean) {
        if (enabled) {
            val state = runtime.value
            if (!state.serviceConnected) {
                deskNotice = Notice("请先开启无障碍服务，再打开自动评论。", isError = true)
                return
            }
            val problem = CommentEngine.configProblem(config.value)
            if (problem != null) {
                deskNotice = Notice("$problem。", isError = true)
                return
            }
            deskNotice = if (state.liveInFront) null else Notice("已开启，进入抖音直播间后自动开始。")
        } else {
            deskNotice = null
        }
        graph.runtime.update { it.copy(commentEnabled = enabled) }
        graph.events.system("自动评论" + if (enabled) "已开启" else "已暂停")
    }

    /** 这次打开自动评论之前，要不要先请用户授权收听直播声音。 */
    fun needsAudioConsent(): Boolean {
        val plan = config.value
        return plan.wantsSpeech &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !graph.audio.listening.value &&
            runtime.value.serviceConnected &&
            CommentEngine.configProblem(plan) == null
    }

    /** 用户同意了录屏授权：打开自动评论，同时开始收听直播声音。 */
    fun enableCommentWithAudio(resultCode: Int, data: Intent) {
        setCommentEnabled(true)
        if (!runtime.value.commentEnabled) return
        if (!startListening(CaptureGrant(resultCode, data))) {
            deskNotice = Notice("无法开始收听直播声音，这次的评论不会参考主播语音。", isError = true)
        }
    }

    /** 用户没给授权：照常打开自动评论，只是不参考主播语音。 */
    fun enableCommentWithoutAudio(reason: String) {
        setCommentEnabled(true)
        if (runtime.value.commentEnabled) {
            deskNotice = Notice("$reason，这次的评论不会参考主播语音。")
        }
    }

    fun setLikeEnabled(enabled: Boolean) {
        if (enabled) {
            val state = runtime.value
            if (!state.serviceConnected) {
                deskNotice = Notice("请先开启无障碍服务，再打开自动点赞。", isError = true)
                return
            }
            deskNotice = if (state.liveInFront) null else Notice("已开启，进入抖音直播间后自动开始。")
        } else {
            deskNotice = null
        }
        graph.runtime.update { it.copy(likeEnabled = enabled) }
        graph.events.system("自动点赞" + if (enabled) "已开启" else "已暂停")
    }

    /** 互动已经开着、只差进直播间时用：打开抖音，方案里填了直播间就直接跳进去。开关保持原样。 */
    fun openDouyin() {
        deskNotice = if (openDouyinFor(config.value)) null else Notice("没有找到抖音，请先安装抖音 App。", isError = true)
    }

    fun returnToDouyin() {
        val opened = DouyinLauncher.open(getApplication<Application>())
        deskNotice = if (opened) null else Notice("没有找到抖音，请先安装抖音 App。", isError = true)
    }

    // ------------------------------------------------------------ 方案

    fun editDraft(change: PlanDraft.() -> PlanDraft) {
        draft = draft.change()
        planNotice = null
    }

    fun stepInterval(direction: Int) {
        val base = draft.interval.toIntOrNull() ?: config.value.intervalSec
        val next = (base + PlanConfig.INTERVAL_STEP * direction)
            .coerceIn(PlanConfig.MIN_INTERVAL, PlanConfig.MAX_INTERVAL)
        editDraft { copy(interval = next.toString()) }
    }

    fun applyTemplate(template: PromptTemplate) {
        draft = draft.copy(prompt = template.prompt)
        planNotice = Notice("已套用「${template.label}」模板，可以继续修改，保存后生效")
    }

    /** 校验并保存方案页上填的内容。有填错的地方时提示出来，返回 false，什么都不保存。 */
    fun savePlan(): Boolean {
        val current = draft
        val seconds = current.interval.toIntOrNull()
        if (seconds == null || seconds !in PlanConfig.MIN_INTERVAL..PlanConfig.MAX_INTERVAL) {
            planNotice = Notice(
                "请检查发送间隔，填写 ${PlanConfig.MIN_INTERVAL}–${PlanConfig.MAX_INTERVAL} 之间的整数秒数。",
                isError = true,
            )
            return false
        }
        if (current.mode == CommentMode.WORDS && current.words.isBlank()) {
            planNotice = Notice("请先填写至少一条评论。", isError = true)
            return false
        }
        if (current.mode == CommentMode.AI && current.apiKey.isBlank()) {
            planNotice = Notice("请填写 DeepSeek API Key。", isError = true)
            return false
        }
        if (current.mode == CommentMode.AI && current.prompt.isBlank()) {
            planNotice = Notice("请填写评论的生成要求。", isError = true)
            return false
        }
        val rates = PlanConfig.MIN_LIKE_RATE..PlanConfig.MAX_LIKE_RATE
        val likeA = current.likeMin.toIntOrNull()
        val likeB = current.likeMax.toIntOrNull()
        if (likeA == null || likeB == null || likeA !in rates || likeB !in rates) {
            planNotice = Notice(
                "请检查点赞频率，填写 ${PlanConfig.MIN_LIKE_RATE}–${PlanConfig.MAX_LIKE_RATE} 之间的整数。",
                isError = true,
            )
            return false
        }
        val bursts = PlanConfig.MIN_BURST..PlanConfig.MAX_BURST
        val burstA = current.burstMin.toIntOrNull()
        val burstB = current.burstMax.toIntOrNull()
        if (burstA == null || burstB == null || burstA !in bursts || burstB !in bursts) {
            planNotice = Notice(
                "请检查连点每轮的次数，填写 ${PlanConfig.MIN_BURST}–${PlanConfig.MAX_BURST} 之间的整数。",
                isError = true,
            )
            return false
        }
        val likeSpot = LikeSpot.clamp(LikeSpot.Spot(current.likeX, current.likeY))

        val saved = config.value.copy(
            mode = current.mode,
            intervalSec = seconds,
            words = current.words.trim(),
            prompt = current.prompt.trim(),
            apiKey = current.apiKey.trim(),
            likeMin = minOf(likeA, likeB),
            likeMax = maxOf(likeA, likeB),
            autoLike = current.autoLike,
            likeStyle = current.likeStyle,
            burstMin = minOf(burstA, burstB),
            burstMax = maxOf(burstA, burstB),
            likeX = likeSpot.x,
            likeY = likeSpot.y,
            roomLink = current.roomLink.trim(),
            audioContext = current.audioContext,
        )
        if (saved.roomLink != config.value.roomLink) roomLinkChanged = saved.roomLink.isNotEmpty()
        graph.config.save(saved)
        draft = PlanDraft.from(saved)
        graph.events.system("已保存${saved.mode.label}方案，间隔 $seconds 秒")
        planNotice = Notice("方案已保存")

        // 方案改成不用主播语音了，就没有理由继续收听
        if (!saved.wantsSpeech && graph.audio.listening.value) {
            val app = getApplication<Application>()
            app.stopService(Intent(app, AudioCaptureService::class.java))
        }
        return true
    }

    // ------------------------------------------------------------ 无障碍

    /** 跳去系统设置开服务；服务连上后会自动回到本应用。需要传 Activity，系统才认得是本应用发起的。 */
    fun goToAccessibilitySettings(activity: Context) {
        graph.awaitingServiceSince = SystemClock.elapsedRealtime()
        if (!AccessibilitySetup.openServiceSettings(activity)) {
            graph.awaitingServiceSince = 0L
            deskNotice = Notice("打不开系统设置，请手动进入「设置 → 无障碍」。", isError = true)
        }
    }

    fun openAppDetails(activity: Context) {
        if (!AccessibilitySetup.openAppDetails(activity)) {
            deskNotice = Notice("打不开应用信息页，请在系统设置的应用列表里找到本应用。", isError = true)
        }
    }

    /** 已用 adb 授权时，直接写系统设置开启服务。 */
    fun enableServiceDirectly() {
        viewModelScope.launch {
            val ok = AccessibilitySetup.enableDirectly(getApplication<Application>())
            deskNotice = if (ok) null else Notice("一键开启失败，请改用「去设置」手动打开。", isError = true)
        }
    }

    // ------------------------------------------------------------ 记录

    fun clearLog() = graph.events.clear()
}
