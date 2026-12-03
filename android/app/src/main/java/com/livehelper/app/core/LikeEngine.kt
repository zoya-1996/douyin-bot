package com.livehelper.app.core

import android.os.SystemClock
import com.livehelper.app.data.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * 自动点赞：每分钟在设定范围内按正态分布取一个次数，均匀铺开并加一点抖动，
 * 每次在直播画面上双击一下。直播间不在前台时这一拍直接跳过，不补点。
 */
class LikeEngine(
    private val scope: CoroutineScope,
    private val graph: AppGraph,
    private val driver: LiveDriver,
) {
    private var job: Job? = null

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
        while (true) {
            val config = graph.config.state.value
            val low = max(1, minOf(config.likeMin, config.likeMax))
            val high = max(low, maxOf(config.likeMin, config.likeMax))
            val count = Humanizer.humanDelay(low, high)
            val slot = MINUTE_MS / count
            val minuteStart = SystemClock.elapsedRealtime()

            for (index in 0 until count) {
                val target = minuteStart + slot * index + Humanizer.humanDelayMs(0, (slot * 0.3).toInt())
                delay(max(0L, target - SystemClock.elapsedRealtime()))
                // doubleTapLike 自己会确认直播间在前台，这里不用再查一遍
                if (driver.doubleTapLike()) onLiked()
            }

            val nextMinute = minuteStart + MINUTE_MS + Humanizer.humanDelayMs(-5000, 5000)
            delay(max(0L, nextMinute - SystemClock.elapsedRealtime()))
        }
    }

    private fun onLiked() {
        graph.events.like()
        graph.stats.addLike()
        graph.runtime.update { it.copy(sessionLikes = it.sessionLikes + 1) }
    }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
