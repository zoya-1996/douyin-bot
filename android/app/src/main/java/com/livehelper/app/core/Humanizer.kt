package com.livehelper.app.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** 与浏览器扩展保持一致的随机化：正态分布取值、带波动的评论间隔。 */
object Humanizer {

    /** Box-Muller 正态分布，均值取区间中点，结果截断在 [min, max]。 */
    fun humanDelay(min: Int, max: Int): Int {
        if (max <= min) return min
        var u = 0.0
        var v = 0.0
        while (u == 0.0) u = Random.nextDouble()
        while (v == 0.0) v = Random.nextDouble()
        val z = sqrt(-2.0 * ln(u)) * cos(2.0 * PI * v)
        val mean = (min + max) / 2.0
        val deviation = (max - min) / 4.0
        return (mean + z * deviation).roundToInt().coerceIn(min, max)
    }

    fun humanDelayMs(min: Int, max: Int): Long = humanDelay(min, max).toLong()

    /** 设定间隔 ±20% 的随机波动，最短 5 秒。 */
    fun commentIntervalMs(seconds: Int): Long {
        val base = seconds * 1000.0
        return max(5000L, (base * (0.8 + Random.nextDouble() * 0.4)).toLong())
    }

    fun jitter(range: Float): Float = (Random.nextFloat() - 0.5f) * 2f * range
}
