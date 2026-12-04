package com.livehelper.app.core

import com.livehelper.app.data.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * 自动点赞：按 [LikeRhythm] 给的节奏在直播画面上点——连点一轮、歇一下、一下一下地点，随机交替。
 * 节奏、连点次数、点在哪都按方案来，每一步重新读一次，所以保存后的改动马上生效。
 *
 * 直播间不在前台时不点也不往下走节奏；刚进直播间（或刚切回来）时先停几秒再动手。
 * 点出了弹窗（连麦时点到了别人的画面）就停手，连着几次都这样就把自动点赞关掉，不会一直弹。
 */
class LikeEngine(
    private val scope: CoroutineScope,
    private val graph: AppGraph,
    private val driver: LiveDriver,
) {
    private enum class Outcome { DONE, INTERRUPTED, POPPED }

    private val gate = RoomGate(
        isReady = driver::isLiveReady,
        // 比评论的停顿短一些：人进了直播间，一般是先点几下赞，过一会儿才开口
        settleMs = { Humanizer.humanDelayMs(3000, 7000) },
    )
    private var job: Job? = null

    /** 上一次点出弹窗之后，又顺利点了多少个赞。 */
    private var likesSincePopup = 0

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { loop() }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun loop() {
        val rhythm = LikeRhythm()
        var popups = 0
        likesSincePopup = 0
        while (true) {
            gate.await()
            val outcome = when (val step = rhythm.next(LikePace.of(graph.config.state.value))) {
                is LikeStep.Rest -> {
                    delay(step.ms)
                    Outcome.DONE
                }
                is LikeStep.Singles -> singles(step)
                is LikeStep.Burst -> burst(step)
            }
            when (outcome) {
                Outcome.DONE -> Unit
                // 点不下去了：正在发评论、有人在碰屏幕、或者画面被挡住了。先让一让再说
                Outcome.INTERRUPTED -> delay(Humanizer.humanDelayMs(1500, 4000))
                Outcome.POPPED -> {
                    // 中间顺利点过一阵，说明位置没问题，之前那次只是碰巧（比如正好有人自己打开了面板）
                    if (likesSincePopup >= CLEAN_STREAK) popups = 0
                    likesSincePopup = 0
                    popups++
                    if (popups >= MAX_POPUPS) {
                        graph.events.system(
                            "点赞连续 $MAX_POPUPS 次点出了弹窗，已关闭自动点赞。多半是连麦时点到了别人的画面：" +
                                "请在方案页把「点赞位置」移到主播自己的画面上，再重新打开",
                        )
                        graph.runtime.update { it.copy(likeEnabled = false) }
                        return
                    }
                    graph.events.system("点赞点出了弹窗，可能点到了连麦嘉宾的画面：先停一会儿。弹窗关掉之后才会继续评论和点赞")
                    delay(Humanizer.humanDelayMs(20_000, 40_000))
                }
            }
        }
    }

    private fun spot(): LikeSpot.Spot {
        val config = graph.config.state.value
        return LikeSpot.clamp(LikeSpot.Spot(config.likeX, config.likeY))
    }

    private suspend fun singles(step: LikeStep.Singles): Outcome {
        for (gap in step.gapsMs) {
            // 每次点完都要等一下看有没有弹窗，这段时间从间隔里扣掉，快慢才和方案里填的一致
            delay(max(0L, gap - POPUP_CHECK_MS))
            if (!driver.doubleTapLike(spot())) return blocked()
            delay(POPUP_CHECK_MS)
            if (driver.likeOpenedPopup()) return Outcome.POPPED
            onLiked()
        }
        return Outcome.DONE
    }

    private suspend fun burst(step: LikeStep.Burst): Outcome {
        // 第一下只是起手，要和第二下合起来才是一次双击，所以不算赞
        if (!driver.tapLike(first = true, around = spot())) return blocked()
        for (gap in step.gapsMs) {
            delay(gap)
            if (!driver.tapLike(first = false, around = spot())) return blocked()
            onLiked()
        }
        delay(POPUP_CHECK_MS)
        return if (driver.likeOpenedPopup()) Outcome.POPPED else Outcome.DONE
    }

    /** 这一下没点成：是上一下点出了弹窗，还是别的原因被打断了。 */
    private fun blocked(): Outcome = if (driver.likeOpenedPopup()) Outcome.POPPED else Outcome.INTERRUPTED

    private fun onLiked() {
        likesSincePopup++
        graph.events.like()
        graph.stats.addLike()
        graph.runtime.update { it.copy(sessionLikes = it.sessionLikes + 1) }
    }

    private companion object {
        /** 点完之后等这么久，弹窗（如果有）才来得及出现。 */
        const val POPUP_CHECK_MS = 400L

        /** 连着这么多次点出弹窗，就把自动点赞关掉。 */
        const val MAX_POPUPS = 3

        /** 顺利点了这么多个赞，之前的弹窗就不算「连着」了。 */
        const val CLEAN_STREAK = 20
    }
}
