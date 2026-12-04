package com.livehelper.app.core

import kotlinx.coroutines.delay

/**
 * 发评论前等直播间回到前台。本来就在直播间里时不耽搁；刚进直播间（或刚从别处切回来）时，
 * 先停几秒再放行：真人不会一进门就开口，而且点了「开始」之后互动已经开着，
 * 去目标直播间的路上可能会路过别的直播间，不能对着路过的直播间发出去。
 */
class RoomGate(
    private val isReady: () -> Boolean,
    private val settleMs: () -> Long = { Humanizer.humanDelayMs(SETTLE_MIN_MS, SETTLE_MAX_MS) },
    private val pollMs: Long = POLL_MS,
    private val announceAfterMs: Long = ANNOUNCE_AFTER_MS,
    /** 等了一阵还没回到直播间时叫一次，用来在记录里说明为什么没在发。 */
    private val onLongWait: () -> Unit = {},
) {
    suspend fun await() {
        if (isReady()) return
        var waited = 0L
        var announced = false
        while (true) {
            while (!isReady()) {
                if (!announced && waited >= announceAfterMs) {
                    onLongWait()
                    announced = true
                }
                delay(pollMs)
                waited += pollMs
            }
            delay(settleMs())
            // 这几秒里又离开了（比如只是路过），接着等
            if (isReady()) return
        }
    }

    companion object {
        const val SETTLE_MIN_MS = 5000
        const val SETTLE_MAX_MS = 10000
        private const val POLL_MS = 1500L
        private const val ANNOUNCE_AFTER_MS = 4500L
    }
}
