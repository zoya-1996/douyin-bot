package com.livehelper.app.core

import com.livehelper.app.data.RoomInfo

sealed interface SendResult {
    data object Sent : SendResult
    data class Failed(val reason: String) : SendResult
}

/** 评论 / 点赞引擎眼里的直播间：只关心「现在能不能操作」和两个动作。 */
interface LiveDriver {
    /** 直播间画面此刻在前台、没有被输入面板或弹窗挡住。 */
    fun isLiveReady(): Boolean

    /** [isLiveReady] 为什么是 false，用一句话说明；可以操作时返回 null。写进记录里，方便知道卡在了哪。 */
    fun notReadyReason(): String?

    fun readRoomInfo(): RoomInfo

    suspend fun sendComment(text: String): SendResult

    /**
     * 在画面上双击一次，落在 [around] 周围。界面正被占用（比如正在发评论）、或直播间不在前台时直接返回 false。
     */
    suspend fun doubleTapLike(around: LikeSpot.Spot): Boolean

    /**
     * 连点里的一小段：一口气点 [gapsMs].size + 1 下，[gapsMs] 是相邻两下之间的间隔。
     * [first] 表示这是一轮连点的第一段：先在 [around] 周围挑个位置落指；后面每一下都落在上一下旁边。
     * 点不了的情况和 [doubleTapLike] 一样，另外用户自己碰了屏幕、把手势打断时也返回 false。
     */
    suspend fun tapLikes(first: Boolean, gapsMs: List<Long>, around: LikeSpot.Spot): Boolean

    /** 上一次点赞没点成的原因；点成了就是 null。 */
    fun likeProblem(): String?

    /**
     * 上一次点赞之后，是不是紧跟着弹出了别的窗口。连麦时点到了别人的画面就会这样：弹出来的是对方的资料卡。
     * 自己发评论时打开的输入面板不算。
     */
    fun likeOpenedPopup(): Boolean
}
