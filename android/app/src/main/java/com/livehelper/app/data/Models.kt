package com.livehelper.app.data

enum class CommentMode(val label: String) {
    WORDS("词库随机"),
    AI("AI 生成"),
}

/** 点赞的节奏，在方案里自己选。 */
enum class LikeStyle(val label: String, val hint: String) {
    STEADY("一下一下点", "只按下面的频率一下一下地点，不连点。"),
    MIXED("连点 + 慢点", "连点一轮，歇几秒，再一下一下地点，随机交替。"),
    EAGER("连点为主", "大部分时间在连点，中间穿插着一下一下地点。"),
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
    /** 一下一下点时，每分钟点几次。 */
    val likeMin: Int = DEFAULT_LIKE_MIN,
    val likeMax: Int = DEFAULT_LIKE_MAX,
    val likeStyle: LikeStyle = LikeStyle.MIXED,
    /** 连点一轮点多少下。 */
    val burstMin: Int = DEFAULT_BURST_MIN,
    val burstMax: Int = DEFAULT_BURST_MAX,
    /** 点赞落在画面的哪里：占屏幕宽、高的比例，实际落点在它周围一小块里（见 core/LikeSpot.kt）。 */
    val likeX: Float = DEFAULT_LIKE_X,
    val likeY: Float = DEFAULT_LIKE_Y,
    /** 点「开始」时要不要一起打开自动点赞。自动评论不用选，开始就一定会开。 */
    val autoLike: Boolean = false,
    /** 点「开始」时直接跳进去的直播间：分享链接或房间号。留空就只打开抖音。 */
    val roomLink: String = "",
    /** AI 模式下，把主播刚说的话（用 DeepSeek 的语音识别转成文字）一起交给 AI。 */
    val audioContext: Boolean = false,
) {
    /** 这一场会不会用到主播语音。语音识别和生成评论共用同一个 DeepSeek Key。 */
    val wantsSpeech: Boolean get() = mode == CommentMode.AI && audioContext && apiKey.isNotBlank()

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
        const val DEFAULT_BURST_MIN = 50
        const val DEFAULT_BURST_MAX = 100
        const val MIN_BURST = 10
        const val MAX_BURST = 300

        /** 默认点在左半边的中上部：不连麦时是干净的画面，两人连麦时是本直播间主播自己那一块。 */
        const val DEFAULT_LIKE_X = 0.26f
        const val DEFAULT_LIKE_Y = 0.27f
        const val DEFAULT_WORDS = "不错\n支持一下\n666\n主播加油"
        /** 「通用」模板。和其它模板一样用聊天的口气写，见 core/PromptTemplates.kt。 */
        const val DEFAULT_PROMPT =
            "你就是直播间里的一个普通观众，边看边随手发弹幕。先看看下面的「主播刚才说的话」和最近弹幕（有正在讲解的商品也看一眼），然后接一句你自己想说的。\n" +
                "就像平时跟朋友聊天那样打字：短一点，15个字以内，想到什么说什么，带点语气词也行，话不用说完整，句尾不用加句号。\n" +
                "可以接主播的话，可以问一句好奇的，也可以说说自己的感受，每次换个说法；别人弹幕里说过的不要照搬。\n" +
                "语音识别出来的字可能有错，明白大概意思就行；实在听不出在讲什么，就顺着弹幕的气氛接一句。\n" +
                "别打招呼，别自我介绍，只发这一句弹幕，不要引号、表情、话题标签和解释。"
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
    /** 「讲解中」商品卡片上的标题和价格，没有卡片时为空。 */
    val product: String = "",
    /** 主播刚才说的话（语音识别结果），没开启或没听到时为空。 */
    val speech: String = "",
)

/**
 * 进程内的运行状态：无障碍服务与界面共用。两个开关只管当前这一场，不落盘：直播结束、服务断开、
 * 进程重启后都回到关闭，要再点一次「开始」才会动，免得用户平时自己看直播时它也跟着发评论。
 */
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
