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

    fun readRoomInfo(): RoomInfo

    suspend fun sendComment(text: String): SendResult

    /** 在画面上双击一次。界面正被占用（比如正在发评论）时直接返回 false。 */
    suspend fun doubleTapLike(): Boolean
}
