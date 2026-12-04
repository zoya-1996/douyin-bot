package com.livehelper.app.core

/**
 * 互动开着、却一直没有直播间在前台：超过 [limitMs] 就该自动关掉。
 *
 * 开关本来只在「直播已结束」时自动关。可如果是用户自己退出了直播间（主播还没下播），开关会一直开着，
 * 过几个小时随手点进别的直播间，评论照样会发出去。有了这条，开关就真的只管一场。
 * 中途离开一会儿（接个电话、回个消息）不受影响，回到直播间就重新计时。
 */
class IdleOff(private val limitMs: Long = LIMIT_MS) {
    private var idleSince = NOT_IDLE

    /** 每看一眼调用一次。[nowMs] 用开机以来的时间，这样手机睡着的时间也算在内。 */
    fun shouldTurnOff(nowMs: Long, armed: Boolean, inLive: Boolean): Boolean {
        if (!armed || inLive) {
            idleSince = NOT_IDLE
            return false
        }
        if (idleSince == NOT_IDLE) idleSince = nowMs
        return nowMs - idleSince >= limitMs
    }

    companion object {
        const val LIMIT_MINUTES = 30
        const val LIMIT_MS = LIMIT_MINUTES * 60_000L
        private const val NOT_IDLE = -1L
    }
}
