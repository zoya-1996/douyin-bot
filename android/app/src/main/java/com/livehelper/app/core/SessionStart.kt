package com.livehelper.app.core

/** 「开始」这个动作的规则和说明文字。方案页的「保存并开始」和工作台的「开始」做的是同一件事，用同一套。 */
object SessionStart {

    /**
     * 开始时要不要按方案里的链接跳进直播间。
     *
     * 抖音里已经停在某个直播间时（[inRoom]），就地开始、不跳：人已经在想要的直播间里了，方案里留着的可能是
     * 上一场的旧链接；而且中途改完方案点「保存并开始」时，也不该把同一个直播间再打开一遍。
     * 唯一的例外是链接刚改过（[linkJustChanged]），那说明就是要换直播间。
     */
    fun jumpsToLink(roomLink: String, inRoom: Boolean, linkJustChanged: Boolean): Boolean =
        roomLink.isNotBlank() && (!inRoom || linkJustChanged)

    /** 一句话说清点下去会发生什么：打开哪些互动，然后去哪。 */
    fun describe(autoLike: Boolean, jumpsToLink: Boolean, inRoom: Boolean): String {
        val what = if (autoLike) "自动评论和自动点赞" else "自动评论"
        val where = when {
            jumpsToLink -> "进入方案里填的直播间"
            inRoom -> "回到抖音里的直播间"
            else -> "打开抖音，进直播间后自动开始"
        }
        return "按方案打开$what，然后$where"
    }
}
