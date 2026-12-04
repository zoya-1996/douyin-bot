package com.livehelper.app.core

import com.livehelper.app.data.PlanConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「开始」之后的事：进直播间前的等待、刚进门时的停顿，以及按钮旁边那句说明。 */
class SessionFlowTest {

    /** 按脚本依次回答「直播间在不在前台」，脚本用完后一直回答「在」。 */
    private class Room(vararg answers: Boolean) {
        private val script = ArrayDeque(answers.toList())
        var asked = 0
            private set

        fun isReady(): Boolean {
            asked++
            return script.removeFirstOrNull() ?: true
        }
    }

    private class Trace {
        var settles = 0
        var announcements = 0
    }

    private fun gate(room: Room, trace: Trace) = RoomGate(
        isReady = room::isReady,
        settleMs = {
            trace.settles++
            2L
        },
        pollMs = 1,
        announceAfterMs = 3,
        onLongWait = { trace.announcements++ },
    )

    private fun await(room: Room, trace: Trace) = runBlocking { withTimeout(5_000) { gate(room, trace).await() } }

    @Test
    fun `already in the room means no waiting`() {
        val room = Room(true)
        val trace = Trace()
        await(room, trace)
        assertEquals(1, room.asked)
        assertEquals("本来就在直播间里，不用再停", 0, trace.settles)
        assertEquals(0, trace.announcements)
    }

    @Test
    fun `entering the room is followed by a pause before the first comment`() {
        // 进门检查不在 → 轮询两次不在 → 进来了 → 停顿之后还在
        val room = Room(false, false, false, true, true)
        val trace = Trace()
        await(room, trace)
        assertEquals(5, room.asked)
        assertEquals(1, trace.settles)
        assertEquals("没等多久，不用往记录里写", 0, trace.announcements)
    }

    @Test
    fun `a room that was only passed through does not get a comment`() {
        // 进门检查不在 → 进了一个直播间 → 停顿时已经划走 → 又不在 → 进了下一个 → 停顿之后还在
        val room = Room(false, true, false, false, true, true)
        val trace = Trace()
        await(room, trace)
        assertEquals(6, room.asked)
        assertEquals("两个直播间各停一次，只有第二次停完才放行", 2, trace.settles)
    }

    @Test
    fun `a long wait is announced once however long it lasts`() {
        // 很久没回直播间 → 回来又走了 → 又等了很久才回来
        val away = BooleanArray(8)
        val room = Room(false, *away, true, false, *away, true, true)
        val trace = Trace()
        await(room, trace)
        assertEquals(2, trace.settles)
        assertEquals(1, trace.announcements)
    }

    @Test
    fun `the default pause is a few seconds, not instant and not forever`() {
        assertTrue(RoomGate.SETTLE_MIN_MS >= 3_000)
        assertTrue(RoomGate.SETTLE_MAX_MS in RoomGate.SETTLE_MIN_MS..15_000)
    }

    @Test
    fun `start is described by what it turns on and where it goes`() {
        assertEquals(
            "按方案打开自动评论，然后打开抖音，进直播间后自动开始",
            SessionStart.describe(autoLike = false, jumpsToLink = false, inRoom = false),
        )
        assertEquals(
            "按方案打开自动评论和自动点赞，然后进入方案里填的直播间",
            SessionStart.describe(autoLike = true, jumpsToLink = true, inRoom = false),
        )
        assertEquals(
            "按方案打开自动评论，然后回到抖音里的直播间",
            SessionStart.describe(autoLike = false, jumpsToLink = false, inRoom = true),
        )
        assertEquals(
            "按方案打开自动评论，然后进入方案里填的直播间",
            SessionStart.describe(autoLike = false, jumpsToLink = true, inRoom = true),
        )
    }

    @Test
    fun `the room link is followed only when there is no room yet or it was just changed`() {
        assertFalse("没填链接", SessionStart.jumpsToLink("  ", inRoom = false, linkJustChanged = false))
        assertTrue("还没进直播间：按链接跳", SessionStart.jumpsToLink("7301", inRoom = false, linkJustChanged = false))
        assertFalse(
            "已经停在某个直播间：就地开始，不被方案里留着的旧链接带走",
            SessionStart.jumpsToLink("7301", inRoom = true, linkJustChanged = false),
        )
        assertTrue("链接刚改过：就是要换直播间", SessionStart.jumpsToLink("7301", inRoom = true, linkJustChanged = true))
        assertFalse(SessionStart.jumpsToLink("", inRoom = true, linkJustChanged = true))
    }

    @Test
    fun `interaction left on with no live room in front turns itself off`() {
        val idle = IdleOff(limitMs = 1_000)
        assertFalse(idle.shouldTurnOff(10_000, armed = true, inLive = true))
        assertFalse("刚离开", idle.shouldTurnOff(10_100, armed = true, inLive = false))
        assertFalse(idle.shouldTurnOff(11_000, armed = true, inLive = false))
        assertTrue("离开满了", idle.shouldTurnOff(11_100, armed = true, inLive = false))
    }

    @Test
    fun `coming back to the room or switching off restarts the countdown`() {
        val idle = IdleOff(limitMs = 1_000)
        assertFalse(idle.shouldTurnOff(0, armed = true, inLive = false))
        assertFalse(idle.shouldTurnOff(900, armed = true, inLive = false))
        assertFalse("回到直播间", idle.shouldTurnOff(950, armed = true, inLive = true))
        assertFalse("重新计时", idle.shouldTurnOff(1_500, armed = true, inLive = false))
        assertFalse(idle.shouldTurnOff(2_400, armed = true, inLive = false))
        assertTrue(idle.shouldTurnOff(2_500, armed = true, inLive = false))

        // 关着的时候不计时；之后再开，从开的那一刻算起，哪怕已经很久没进过直播间
        assertFalse(idle.shouldTurnOff(100_000, armed = false, inLive = false))
        assertFalse("刚点了开始，不能马上又被关掉", idle.shouldTurnOff(200_000, armed = true, inLive = false))
        assertTrue(idle.shouldTurnOff(201_000, armed = true, inLive = false))
    }

    @Test
    fun `likes do not start along unless the plan says so`() {
        assertFalse(PlanConfig().autoLike)
        assertEquals("", PlanConfig().roomLink)
    }
}
