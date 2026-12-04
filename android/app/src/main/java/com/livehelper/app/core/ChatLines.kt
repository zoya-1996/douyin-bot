package com.livehelper.app.core

/**
 * 弹幕区读到的原始文字行里带着观众昵称（「昵称：内容」）、@ 某人，还有进场 / 点赞 / 送礼通知。
 * 交给 AI 之前只留「大家说了什么」：AI 看不到昵称，也就不会在评论里点名。
 */
object ChatLines {

    /** 开头的「昵称：」。抖音昵称最长 20 个字，多留一点给前面的等级徽章占位符。 */
    private val SPEAKER = Regex("^[^:：]{1,30}[:：]\\s*")
    private val MENTION = Regex("[@＠][^\\s@＠]{1,30}\\s*")

    /** 平台自己的提示，不是谁说的话。 */
    private val SYSTEM = listOf("欢迎来到直播间", "严禁", "未成年", "系统提示")

    /** 没有「昵称：」开头的行里，这些是「某某来了」「某某送出了…」一类的通知，整行只有昵称和动作。 */
    private val NOTICE_ENDINGS = listOf("来了", "进入直播间", "进入了直播间")
    private val NOTICE_WORDS = listOf(
        "点赞了", "送出", "送给", "关注了主播", "分享了直播", "加入了粉丝团", "加入粉丝团", "成为了", "欢迎",
    )

    fun withoutNames(lines: List<String>): List<String> = lines.mapNotNull(::content).distinct()

    /** 一行里真正说的话；这一行不是谁说的话（或去掉名字后什么都不剩）时返回 null。 */
    fun content(line: String): String? {
        val text = line.trim()
        if (SYSTEM.any { text.contains(it) }) return null
        val speaker = SPEAKER.find(text)
        val said = if (speaker != null) {
            text.substring(speaker.range.last + 1)
        } else {
            if (NOTICE_ENDINGS.any { text.endsWith(it) } || NOTICE_WORDS.any { text.contains(it) }) return null
            text
        }
        return said.replace(MENTION, "").trim().ifEmpty { null }
    }
}
