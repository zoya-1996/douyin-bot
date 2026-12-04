package com.livehelper.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import com.livehelper.app.core.Humanizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.random.Random

/** 通过无障碍服务注入真实的触摸手势。 */
internal class Gestures(private val service: AccessibilityService) {

    suspend fun tap(x: Float, y: Float): Boolean {
        val gesture = GestureDescription.Builder()
            .addStroke(press(x, y, startAt = 0, duration = Random.nextLong(40, 80)))
            .build()
        return dispatch(gesture)
    }

    /** 同一位置连点两下，间隔与落点都带一点随机。 */
    suspend fun doubleTap(x: Float, y: Float): Boolean {
        val first = Random.nextLong(35, 70)
        val gap = Random.nextLong(60, 120)
        val second = Random.nextLong(35, 70)
        val gesture = GestureDescription.Builder()
            .addStroke(press(x, y, startAt = 0, duration = first))
            .addStroke(press(x + Humanizer.jitter(3f), y + Humanizer.jitter(3f), startAt = first + gap, duration = second))
            .build()
        return dispatch(gesture)
    }

    /**
     * 一口气连点几下：依次落在 [points] 上，[gapsMs] 是相邻两下之间抬着手的时间。
     * 整串放在同一个手势里，间隔由系统掐，不受我们这边忙不忙的影响。
     */
    suspend fun taps(points: List<Pair<Float, Float>>, gapsMs: List<Long>): Boolean {
        if (points.isEmpty() || points.size > GestureDescription.getMaxStrokeCount()) return false
        val builder = GestureDescription.Builder()
        var startAt = 0L
        points.forEachIndexed { index, (x, y) ->
            val duration = Random.nextLong(35, 70)
            builder.addStroke(press(x, y, startAt, duration))
            startAt += duration + (gapsMs.getOrNull(index) ?: 0L)
        }
        return dispatch(builder.build())
    }

    private fun press(x: Float, y: Float, startAt: Long, duration: Long): GestureDescription.StrokeDescription {
        val px = max(1f, x)
        val py = max(1f, y)
        val path = Path().apply {
            moveTo(px, py)
            lineTo(px + 0.5f, py + 0.5f)
        }
        return GestureDescription.StrokeDescription(path, startAt, duration)
    }

    private suspend fun dispatch(gesture: GestureDescription): Boolean =
        withTimeoutOrNull(DISPATCH_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val callback = object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                val accepted = try {
                    service.dispatchGesture(gesture, callback, null)
                } catch (_: Exception) {
                    false
                }
                if (!accepted && continuation.isActive) continuation.resume(false)
            }
        } ?: false

    private companion object {
        const val DISPATCH_TIMEOUT_MS = 2500L
    }
}
