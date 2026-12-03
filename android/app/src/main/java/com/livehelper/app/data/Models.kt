package com.livehelper.app.data

enum class CommentMode(val label: String) {
    WORDS("词库随机"),
    AI("AI 生成"),
}

enum class EventKind(val label: String) {
    COMMENT("评论"),
    LIKE("点赞"),
    SYSTEM("系统"),
}

/** 评论方案：对应设计稿「方案」页，保存后才会生效。 */
data class PlanConfig(
    val mode: CommentMode = CommentMode.WORDS,
    val intervalSec: Int = DEFAULT_INTERVAL,
    val words: String = DEFAULT_WORDS,
    val prompt: String = DEFAULT_PROMPT,
    val apiKey: String = "",
    val likeMin: Int = DEFAULT_LIKE_MIN,
    val likeMax: Int = DEFAULT_LIKE_MAX,
    val roomLink: String = "",
) {
    fun wordList(): List<String> = words.lines().map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        const val DEFAULT_INTERVAL = 90
        const val MIN_INTERVAL = 5
        const val MAX_INTERVAL = 3600
        const val INTERVAL_STEP = 15
        const val DEFAULT_LIKE_MIN = 20
        const val DEFAULT_LIKE_MAX = 50
        const val MIN_LIKE_RATE = 1
        const val MAX_LIKE_RATE = 60
        const val DEFAULT_WORDS = "不错\n支持一下\n666\n主播加油"
        const val DEFAULT_PROMPT =
            "请根据下面的直播间信息，生成一条15个字以内、自然口语化的抖音直播间弹幕，只输出弹幕内容本身，不要任何解释"
    }
}

data class LogEvent(
    val id: Long,
    val kind: EventKind,
    val text: String,
    val at: Long,
    val count: Int = 1,
)

/** 跨场次累计，持久化保存。 */
data class Totals(
    val comments: Int = 0,
    val likes: Int = 0,
)

data class RoomInfo(
    val host: String = "",
    val recentChat: List<String> = emptyList(),
)

/** 进程内的运行状态：无障碍服务与界面共用。开关不落盘，进程重启后默认关闭。 */
data class RuntimeState(
    val serviceConnected: Boolean = false,
    /** 已接入某个直播间（切到别的 App 时仍保持）。 */
    val roomAttached: Boolean = false,
    /** 直播间当前就在前台，可以操作。 */
    val liveInFront: Boolean = false,
    val host: String = "",
    val commentEnabled: Boolean = false,
    val likeEnabled: Boolean = false,
    val generating: Boolean = false,
    val sessionComments: Int = 0,
    val sessionLikes: Int = 0,
    val sessionStartedAt: Long = 0L,
)

enum class RoomPhase { NO_SERVICE, WAITING, LIVE, BACKGROUND }

val RuntimeState.phase: RoomPhase
    get() = when {
        !serviceConnected -> RoomPhase.NO_SERVICE
        !roomAttached -> RoomPhase.WAITING
        liveInFront -> RoomPhase.LIVE
        else -> RoomPhase.BACKGROUND
    }
