package com.livehelper.app.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min

/**
 * 直播间最近一小段声音。只放在内存的环形缓冲里，最多 [KEEP_SECONDS] 秒，新的覆盖旧的；
 * 停止收听时整段清零。任何时候都不写文件。
 *
 * 只留直播间在前台时录到的声音。点了「开始」之后内录就开着，可人还在去直播间的路上：这时抖音放的是
 * 推荐视频之类别的声音，留下来就会被当成「主播刚才说的话」。离开一阵再回来，之前留的也一并丢掉。
 */
class LiveAudio {
    private val ring = ShortArray(SAMPLE_RATE * KEEP_SECONDS)
    private var next = 0
    private var filled = 0

    /** 直播间在前台时，已经连续多少个采样没有声音。 */
    private var quiet = 0

    /** 已经连续多少个采样不在直播间（数到 [AWAY_RESET_SAMPLES] 为止）。 */
    private var away = 0

    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    private val _silent = MutableStateFlow(false)

    /**
     * 收听着，但直播间在前台已经连续 [RECENT_SECONDS] 秒没录到声音：要么直播间静音了，
     * 要么抖音 / 系统不让内录（那样录到的全是 0）。一录到声音就恢复。
     */
    val silent: StateFlow<Boolean> = _silent.asStateFlow()

    @Synchronized
    fun start() {
        wipe()
        _listening.value = true
    }

    @Synchronized
    fun stop() {
        _listening.value = false
        wipe()
    }

    /** [inRoom]：这一小段是不是直播间在前台时录的。不是的话不留，也不算进「没录到声音」。 */
    @Synchronized
    fun append(buffer: ShortArray, count: Int, inRoom: Boolean = true) {
        if (!inRoom) {
            away = min(AWAY_RESET_SAMPLES, away + count)
            return
        }
        // 离开过一阵再回来：之前留的和现在接不上了（可能已经换了直播间），从头攒
        if (away >= AWAY_RESET_SAMPLES) wipe()
        away = 0

        var loud = false
        for (index in 0 until count) {
            val sample = buffer[index]
            if (sample > QUIET_PEAK || sample < -QUIET_PEAK) loud = true
            ring[next] = sample
            next = (next + 1) % ring.size
        }
        filled = min(ring.size, filled + count)

        if (loud) {
            quiet = 0
            _silent.value = false
        } else {
            quiet = min(SILENT_SAMPLES, quiet + count)
            if (quiet >= SILENT_SAMPLES) _silent.value = true
        }
    }

    /** 最近 [seconds] 秒的一份拷贝；没在收听或攒的声音还太短时返回 null。 */
    @Synchronized
    fun recent(seconds: Int): ShortArray? {
        if (!_listening.value) return null
        val count = min(filled, seconds * SAMPLE_RATE)
        if (count < MIN_SECONDS * SAMPLE_RATE) return null
        val copy = ShortArray(count)
        var position = (next - count + ring.size) % ring.size
        for (index in 0 until count) {
            copy[index] = ring[position]
            position = (position + 1) % ring.size
        }
        return copy
    }

    private fun wipe() {
        ring.fill(0)
        next = 0
        filled = 0
        quiet = 0
        away = 0
        _silent.value = false
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val KEEP_SECONDS = 30

        /**
         * 生成评论时参考最近这么长的一段声音。直播间在前台、却连续这么久都没有声音，
         * 就算「没录到声音」：到这时下一条评论已经没有语音可参考了。
         */
        const val RECENT_SECONDS = 20

        /** 峰值不超过这个数（约 -50 dB）的声音当作静音。 */
        const val QUIET_PEAK = 100

        /**
         * 离开直播间这么久再回来，就把之前留的声音丢掉。短于这个的当作一晃而过（比如弹了个面板），接着攒。
         * 直播间在不在前台每 2 秒才看一次，所以不能定得比这更短。
         */
        const val AWAY_RESET_SECONDS = 3

        private const val SILENT_SAMPLES = RECENT_SECONDS * SAMPLE_RATE
        private const val AWAY_RESET_SAMPLES = AWAY_RESET_SECONDS * SAMPLE_RATE
        private const val MIN_SECONDS = 3
    }
}
