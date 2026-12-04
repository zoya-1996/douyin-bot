package com.livehelper.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.livehelper.app.MainActivity
import com.livehelper.app.core.CommentEngine
import com.livehelper.app.core.DouyinLauncher
import com.livehelper.app.core.IdleOff
import com.livehelper.app.core.LikeEngine
import com.livehelper.app.data.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 无障碍服务：负责盯住抖音直播间、并在里面执行评论和点赞。
 * 两个开关由界面控制（点「开始」，或工作台上手动开关），这里只是照着开关启停引擎。
 */
class LiveAccessibilityService : AccessibilityService() {

    private var scope: CoroutineScope? = null
    private var ui: DouyinUi? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val graph = AppGraph.get(this)
        // 没接住的异常默认会让整个应用闪退，开关跟着全关，在抖音里看就是「突然没动静了」。接住并写进记录
        val onError = CoroutineExceptionHandler { _, error ->
            graph.events.system("后台出错：${error.message ?: error.javaClass.simpleName}")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + onError).also { this.scope = it }
        val ui = DouyinUi(this).also { this.ui = it }
        val comments = CommentEngine(scope, graph, ui)
        val likes = LikeEngine(scope, graph, ui)

        graph.runtime.update { it.copy(serviceConnected = true) }
        graph.events.system("无障碍服务已连接")
        reportInterruptedSession(graph)
        returnToAppIfSetupPending(graph)

        val main = Handler(Looper.getMainLooper())
        graph.toaster = { text ->
            main.post { runCatching { Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show() } }
        }

        scope.launch {
            graph.runtime.state.map { it.commentEnabled || it.likeEnabled }.distinctUntilChanged().collect { armed ->
                graph.sessionMark.armed = armed
            }
        }
        scope.launch {
            graph.runtime.state.map { it.commentEnabled }.distinctUntilChanged().collect { enabled ->
                if (enabled) comments.start() else comments.stop()
            }
        }
        scope.launch {
            graph.runtime.state.map { it.likeEnabled }.distinctUntilChanged().collect { enabled ->
                if (enabled) likes.start() else likes.stop()
            }
        }
        scope.launch { watchRoom(graph, ui) }
    }

    /**
     * 上一次互动还开着，应用就没了：不是自己结束的（那样会先把记号清掉），是被系统关掉或者闪退了。
     * 这种情况开关会悄悄回到关闭，在抖音里看就是「动了几下就不动了」，所以要明说。
     */
    private fun reportInterruptedSession(graph: AppGraph) {
        if (!graph.sessionMark.armed) return
        graph.sessionMark.armed = false
        graph.events.system("上一次互动进行到一半，应用被关掉了（被系统清理或者闪退），所以评论和点赞都停了。$BACKGROUND_ADVICE")
    }

    /** 用户是从本应用跳去设置开的服务：开好后直接把本应用带回前台，省得再手动切回来。 */
    private fun returnToAppIfSetupPending(graph: AppGraph) {
        val since = graph.awaitingServiceSince
        if (since == 0L || SystemClock.elapsedRealtime() - since > RETURN_WINDOW_MS) return
        graph.awaitingServiceSince = 0L
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val change = event ?: return
        if (change.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!DouyinLauncher.isDouyin(change.packageName)) return
        ui?.onWindowState(change.windowId, change.className?.toString().orEmpty())
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        val running = scope ?: return
        scope = null
        ui = null
        running.cancel()
        val graph = AppGraph.get(this)
        graph.toaster = null
        // 这是正常断开（用户关了服务），不算被打断
        graph.sessionMark.armed = false
        graph.runtime.update {
            it.copy(
                serviceConnected = false,
                roomAttached = false,
                liveInFront = false,
                commentEnabled = false,
                likeEnabled = false,
                generating = false,
            )
        }
        graph.events.system("无障碍服务已断开")
    }

    /**
     * 每隔两秒看一眼抖音当前的界面，维护「是否接入直播间」的状态，并划分场次：
     * 第一次进直播间、离开超过 [SESSION_GAP_MS] 后再进、或主播换了，都算新的一场。
     */
    private suspend fun watchRoom(graph: AppGraph, ui: DouyinUi) {
        var missesInDouyin = 0
        var lastLiveAt = 0L
        var probeTick = 0
        var pendingHost = ""
        val idle = IdleOff()
        var lastTickAt = SystemClock.uptimeMillis()
        var freezeReportedAt = 0L

        while (true) {
            delay(WATCH_INTERVAL_MS)

            // 这一圈本该两秒，实际隔了很久：整个应用被系统暂停过。用的是「手机醒着的时间」，
            // 所以熄屏睡眠不算；手机醒着我们却没在跑，只能是被后台管理按住了
            val tickAt = SystemClock.uptimeMillis()
            val stalledMs = tickAt - lastTickAt - WATCH_INTERVAL_MS
            lastTickAt = tickAt
            val current = graph.runtime.state.value
            if (stalledMs >= FREEZE_MS && (current.commentEnabled || current.likeEnabled) &&
                (freezeReportedAt == 0L || tickAt - freezeReportedAt >= FREEZE_REPEAT_MS)
            ) {
                freezeReportedAt = tickAt
                graph.alert(
                    "应用刚才被系统暂停了大约 ${stalledMs / 1000} 秒，这期间评论和点赞都动不了。$BACKGROUND_ADVICE",
                    brief = "刚才被系统暂停了 ${stalledMs / 1000} 秒，请允许本应用后台运行",
                )
            }

            if (ui.isBusy) continue

            // 读抖音的界面要跨进程，偶尔会抛异常：这一眼不算，下一眼再看
            val snapshot = try {
                ui.snapshot()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            val now = SystemClock.elapsedRealtime()
            val before = graph.runtime.state.value

            if (idle.shouldTurnOff(now, before.commentEnabled || before.likeEnabled, snapshot.liveReady)) {
                turnOffIdle(graph)
            }

            if (snapshot.liveReady) {
                missesInDouyin = 0
                val firstSight = lastLiveAt == 0L || now - lastLiveAt > SESSION_GAP_MS
                val resumed = !before.liveInFront
                var host = before.host
                var hostChanged = false

                if (firstSight || resumed || probeTick++ % HOST_PROBE_EVERY == 0) {
                    val probed = ui.readRoomInfo().host
                    when {
                        firstSight -> host = probed
                        probed.isEmpty() || probed == host -> pendingHost = ""
                        host.isEmpty() -> host = probed
                        // 换主播要连续两次读到同一个新名字才算数，避免偶尔读错导致场次被清零
                        probed == pendingHost -> {
                            host = probed
                            hostChanged = true
                            pendingHost = ""
                        }
                        else -> pendingHost = probed
                    }
                }
                lastLiveAt = now

                if (firstSight || hostChanged) {
                    graph.runtime.update {
                        it.copy(
                            roomAttached = true,
                            liveInFront = true,
                            host = host,
                            sessionComments = 0,
                            sessionLikes = 0,
                            sessionStartedAt = System.currentTimeMillis(),
                        )
                    }
                    graph.events.system(if (host.isEmpty()) "已进入直播间" else "已进入直播间：@$host")
                } else {
                    graph.runtime.update { it.copy(roomAttached = true, liveInFront = true, host = host) }
                }
            } else if (snapshot.inDouyin) {
                if (before.roomAttached && ui.liveEnded()) {
                    endSession(graph)
                    lastLiveAt = 0L
                    missesInDouyin = 0
                    continue
                }
                // 抖音在前台但看不到直播间：可能只是开了礼物 / 商品面板，多等几拍再判定离开
                missesInDouyin++
                val detached = missesInDouyin >= DETACH_AFTER_MISSES
                graph.runtime.update {
                    it.copy(liveInFront = false, roomAttached = it.roomAttached && !detached)
                }
            } else {
                // 切到了别的 App（比如回到本应用），保留接入状态
                missesInDouyin = 0
                graph.runtime.update { it.copy(liveInFront = false) }
            }
        }
    }

    /** 开着互动却太久没回直播间：这一场当作已经结束，把开关关掉。接入状态和本场数字不动。 */
    private fun turnOffIdle(graph: AppGraph) {
        graph.alert(
            "已经 ${IdleOff.LIMIT_MINUTES} 分钟没有回到直播间，互动已自动关闭；要继续的话再点一次「开始」",
            brief = "太久没回直播间，互动已自动关闭",
        )
        graph.runtime.update { it.copy(commentEnabled = false, likeEnabled = false, generating = false) }
    }

    private fun endSession(graph: AppGraph) {
        val state = graph.runtime.state.value
        val elapsed: Long = if (state.sessionStartedAt > 0L) {
            (System.currentTimeMillis() - state.sessionStartedAt) / 1000L
        } else {
            0L
        }
        val duration = String.format(Locale.US, "%02d:%02d:%02d", elapsed / 3600, elapsed % 3600 / 60, elapsed % 60)
        graph.events.system(
            "直播已结束：本场评论 ${state.sessionComments} 条，点赞 ${state.sessionLikes} 次，时长 $duration",
        )
        graph.runtime.update {
            it.copy(
                roomAttached = false,
                liveInFront = false,
                commentEnabled = false,
                likeEnabled = false,
                generating = false,
            )
        }
    }

    private companion object {
        const val WATCH_INTERVAL_MS = 2000L
        const val SESSION_GAP_MS = 5 * 60_000L
        const val DETACH_AFTER_MISSES = 8
        const val HOST_PROBE_EVERY = 5
        const val RETURN_WINDOW_MS = 5 * 60_000L

        /** 看一眼直播间的这一圈晚了这么久，就算被系统暂停过。正常情况下一圈最多晚一两秒。 */
        const val FREEZE_MS = 15_000L

        /** 被暂停的提示最多这么久说一次。 */
        const val FREEZE_REPEAT_MS = 5 * 60_000L

        const val BACKGROUND_ADVICE =
            "这是手机的省电 / 后台管理造成的，请在系统设置里允许本应用后台运行" +
                "（荣耀 / 华为：设置 → 应用和服务 → 应用启动管理，关掉本应用的「自动管理」，" +
                "打开「允许后台活动」；并在最近任务里把本应用锁住），然后重新点「开始」"
    }
}
