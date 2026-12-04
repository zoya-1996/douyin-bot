package com.livehelper.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.livehelper.app.MainActivity
import com.livehelper.app.core.CommentEngine
import com.livehelper.app.core.DouyinLauncher
import com.livehelper.app.core.IdleOff
import com.livehelper.app.core.LikeEngine
import com.livehelper.app.data.AppGraph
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
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { this.scope = it }
        val ui = DouyinUi(this).also { this.ui = it }
        val comments = CommentEngine(scope, graph, ui)
        val likes = LikeEngine(scope, graph, ui)

        graph.runtime.update { it.copy(serviceConnected = true) }
        graph.events.system("无障碍服务已连接")
        returnToAppIfSetupPending(graph)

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
        ui?.lastWindowClass = change.className?.toString().orEmpty()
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

        while (true) {
            delay(WATCH_INTERVAL_MS)
            if (ui.isBusy) continue

            val snapshot = ui.snapshot()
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
        graph.events.system(
            "已经 ${IdleOff.LIMIT_MINUTES} 分钟没有回到直播间，互动已自动关闭；要继续的话再点一次「开始」",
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
    }
}
