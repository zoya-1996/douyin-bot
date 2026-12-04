package com.livehelper.app.core

import com.livehelper.app.data.AppGraph
import kotlinx.coroutines.CancellationException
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
 *
 * 人在抖音里看不到这边的状态，所以凡是会让点赞停下来一阵的情况——故意歇着、等直播间、点不下去——
 * 都往记录里写一行，回来一看就知道是在歇还是卡住了。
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
        // 每发一条评论，输入面板都会挡住直播间几秒，那种不用说；等得久了才写进记录
        announceAfterMs = STUCK_NOTICE_MS,
        onLongWait = {
            val reason = driver.notReadyReason() ?: "直播间到前台后继续"
            graph.alert("自动点赞等待中：$reason", brief = "点赞在等直播间（$reason）")
        },
    )
    private var job: Job? = null

    /** 上一次点出弹窗之后，又顺利点了多少个赞。 */
    private var likesSincePopup = 0

    /** 连着点出了几次弹窗。 */
    private var popups = 0

    /** 从什么时候起一直点不下去（[System.nanoTime]）；点得下去时是 0。 */
    private var stuckSince = 0L
    private var stuckReported = false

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
        popups = 0
        likesSincePopup = 0
        stuckSince = 0L
        stuckReported = false
        while (true) {
            val carryOn = try {
                step(rhythm)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读界面、发手势都要跨进程，偶尔会抛异常；不能让它把整个点赞（甚至整个应用）带停
                graph.events.system("点赞出了点问题（${e.message ?: e.javaClass.simpleName}），稍后继续")
                delay(ERROR_PAUSE_MS)
                true
            }
            if (!carryOn) return
        }
    }

    /** 走一步节奏。返回 false 表示自动点赞已经被关掉，不用再继续。 */
    private suspend fun step(rhythm: LikeRhythm): Boolean {
        gate.await()
        val outcome = when (val step = rhythm.next(LikePace.of(graph.config.state.value))) {
            is LikeStep.Rest -> {
                if (step.ms >= LONG_REST_MS) {
                    graph.events.system("点赞歇一会儿，大约 ${step.ms / 1000} 秒后继续")
                }
                delay(step.ms)
                Outcome.DONE
            }
            is LikeStep.Singles -> singles(step)
            is LikeStep.Burst -> burst(step)
        }
        when (outcome) {
            Outcome.DONE -> Unit
            // 点不下去了：正在发评论、有人在碰屏幕、或者画面被挡住了。先让一让再说
            Outcome.INTERRUPTED -> {
                noteStuck()
                delay(Humanizer.humanDelayMs(1500, 4000))
            }
            Outcome.POPPED -> {
                // 中间顺利点过一阵，说明位置没问题，之前那次只是碰巧（比如正好有人自己打开了面板）
                if (likesSincePopup >= CLEAN_STREAK) popups = 0
                likesSincePopup = 0
                popups++
                if (popups >= MAX_POPUPS) {
                    graph.alert(
                        "点赞连续 $MAX_POPUPS 次点出了弹窗，已关闭自动点赞。多半是连麦时点到了别人的画面：" +
                            "请在方案页把「点赞位置」移到主播自己的画面上，再重新打开",
                        brief = "点赞连续点出弹窗，已关闭自动点赞",
                    )
                    graph.runtime.update { it.copy(likeEnabled = false) }
                    return false
                }
                graph.alert(
                    "点赞点出了弹窗，可能点到了连麦嘉宾的画面：先停一会儿。弹窗关掉之后才会继续评论和点赞",
                    brief = "点赞点出了弹窗，关掉它才会继续",
                )
                delay(Humanizer.humanDelayMs(20_000, 40_000))
            }
        }
        return true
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
            onLiked(1)
        }
        return Outcome.DONE
    }

    private suspend fun burst(step: LikeStep.Burst): Outcome {
        for ((index, run) in step.runs().withIndex()) {
            delay(run.pauseMs)
            if (!driver.tapLikes(first = index == 0, gapsMs = run.gapsMs, around = spot())) return blocked()
            // 每一段的头一下只是起手，要和第二下合起来才是一次双击，所以不算赞
            onLiked(run.taps - 1)
        }
        delay(POPUP_CHECK_MS)
        return if (driver.likeOpenedPopup()) Outcome.POPPED else Outcome.DONE
    }

    /** 这一下没点成：是上一下点出了弹窗，还是别的原因被打断了。 */
    private fun blocked(): Outcome = if (driver.likeOpenedPopup()) Outcome.POPPED else Outcome.INTERRUPTED

    private fun onLiked(count: Int) {
        if (count <= 0) return
        if (stuckReported) graph.events.system("点赞恢复了")
        stuckSince = 0L
        stuckReported = false
        likesSincePopup += count
        repeat(count) {
            graph.events.like()
            graph.stats.addLike()
        }
        graph.runtime.update { it.copy(sessionLikes = it.sessionLikes + count) }
    }

    /** 点不下去的时候记一笔；一直这样超过 [STUCK_NOTICE_MS]，就把原因写进记录（只写一次，恢复后再卡才会再写）。 */
    private fun noteStuck() {
        val now = System.nanoTime()
        if (stuckSince == 0L) stuckSince = now
        if (stuckReported || (now - stuckSince) / 1_000_000 < STUCK_NOTICE_MS) return
        stuckReported = true
        val problem = driver.likeProblem() ?: "原因不明"
        graph.alert("点赞一直点不下去：$problem。恢复之后会自动继续", brief = "点赞点不下去（$problem）")
    }

    private companion object {
        /** 点完之后等这么久，弹窗（如果有）才来得及出现。 */
        const val POPUP_CHECK_MS = 400L

        /** 连着这么多次点出弹窗，就把自动点赞关掉。 */
        const val MAX_POPUPS = 3

        /** 顺利点了这么多个赞，之前的弹窗就不算「连着」了。 */
        const val CLEAN_STREAK = 20

        /** 点不下去、或者等直播间，超过这么久就在记录里说一声。发一条评论只挡几秒，远到不了这么久。 */
        const val STUCK_NOTICE_MS = 15_000L

        /** 故意歇着超过这么久，也在记录里说一声，免得被当成卡住了。 */
        const val LONG_REST_MS = 15_000L

        const val ERROR_PAUSE_MS = 5_000L
    }
}
