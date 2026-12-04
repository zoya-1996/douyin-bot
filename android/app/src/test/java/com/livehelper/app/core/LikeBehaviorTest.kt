package com.livehelper.app.core

import com.livehelper.app.data.LikeStyle
import com.livehelper.app.data.PlanConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** 点赞点在哪、按什么节奏点。 */
class LikeBehaviorTest {

    private fun pace(
        style: LikeStyle = LikeStyle.MIXED,
        likeMin: Int = 20,
        likeMax: Int = 50,
        burstMin: Int = 50,
        burstMax: Int = 100,
    ) = LikePace.of(
        PlanConfig(likeStyle = style, likeMin = likeMin, likeMax = likeMax, burstMin = burstMin, burstMax = burstMax),
    )

    /** 用固定的随机种子走很多步，覆盖各种分支，结果又能复现。 */
    private fun steps(seed: Int, count: Int, pace: LikePace = pace()): List<LikeStep> {
        val rhythm = LikeRhythm(Random(seed))
        return List(count) { rhythm.next(pace) }
    }

    private fun runs(style: LikeStyle) = (1..40).map { seed -> steps(seed, 60, pace(style)) }

    private val mixedRuns = runs(LikeStyle.MIXED)

    // ------------------------------------------------------------------ 点在哪

    @Test
    fun `by default likes land on the host's own half of the picture`() {
        // 两人连麦时画面左右各一块，右边那块是对方：点上去弹的是对方的资料卡
        val center = LikeSpot.DEFAULT
        assertEquals(LikeSpot.DEFAULT, LikeSpot.Spot(PlanConfig().likeX, PlanConfig().likeY))
        assertTrue("离中线要留出余量", center.x + LikeSpot.REACH_X <= 0.42f)

        val random = Random(7)
        var spot = LikeSpot.fresh(center, random)
        repeat(5_000) { round ->
            spot = when (round % 3) {
                0 -> LikeSpot.fresh(center, random)
                1 -> LikeSpot.wander(center, spot, random)
                else -> LikeSpot.near(center, spot, random)
            }
            assertTrue("x=${spot.x}", spot.x in 0.1f..0.42f)
            assertTrue("y=${spot.y}", spot.y in 0.2f..0.35f)
        }
    }

    @Test
    fun `likes stay inside a small block around wherever the plan puts them`() {
        val random = Random(5)
        for (preset in LikeSpot.PRESETS) {
            val center = preset.spot
            assertEquals("预设位置本身要在允许的范围里", center, LikeSpot.clamp(center))
            var spot = LikeSpot.fresh(center, random)
            repeat(2_000) { round ->
                spot = if (round % 2 == 0) LikeSpot.wander(center, spot, random) else LikeSpot.near(center, spot, random)
                assertTrue(preset.label, abs(spot.x - center.x) <= LikeSpot.REACH_X + 1e-6f)
                assertTrue(preset.label, abs(spot.y - center.y) <= LikeSpot.REACH_Y + 1e-6f)
            }
        }
        // 多人连麦时一格画面大约是屏幕宽的三分之一：落点的范围要能整个放进一格里
        assertTrue(LikeSpot.REACH_X * 2 < 0.3f)
        assertTrue(LikeSpot.REACH_Y * 2 < 0.12f)
    }

    @Test
    fun `the position can be moved but never onto the top bar, the chat or the screen edge`() {
        assertEquals(LikeSpot.Spot(LikeSpot.MIN_X, LikeSpot.MIN_Y), LikeSpot.clamp(LikeSpot.Spot(0f, 0f)))
        assertEquals(LikeSpot.Spot(LikeSpot.MAX_X, LikeSpot.MAX_Y), LikeSpot.clamp(LikeSpot.Spot(1f, 1f)))
        assertEquals(LikeSpot.Spot(0.7f, 0.3f), LikeSpot.clamp(LikeSpot.Spot(0.7f, 0.3f)))
        // 放到最边上时，落点的范围仍然在屏幕里面、在主播栏下面、在弹幕区上面
        assertTrue(LikeSpot.MIN_X - LikeSpot.REACH_X > 0.03f && LikeSpot.MAX_X + LikeSpot.REACH_X < 0.97f)
        assertTrue(LikeSpot.MIN_Y - LikeSpot.REACH_Y > 0.12f && LikeSpot.MAX_Y + LikeSpot.REACH_Y < 0.55f)
    }

    @Test
    fun `moving the position in the plan pulls the next like over to it`() {
        val random = Random(3)
        val old = LikeSpot.Spot(0.26f, 0.27f)
        val moved = LikeSpot.Spot(0.70f, 0.40f)
        val next = LikeSpot.near(moved, LikeSpot.fresh(old, random), random)
        assertTrue(abs(next.x - moved.x) <= LikeSpot.REACH_X + 1e-6f)
        assertTrue(abs(next.y - moved.y) <= LikeSpot.REACH_Y + 1e-6f)
    }

    @Test
    fun `a burst stays put while single likes drift a little`() {
        val random = Random(11)
        val center = LikeSpot.DEFAULT

        var finger = center
        repeat(100) {
            val next = LikeSpot.near(center, finger, random)
            assertTrue(abs(next.x - finger.x) <= LikeSpot.JITTER_X + 1e-6f)
            assertTrue(abs(next.y - finger.y) <= LikeSpot.JITTER_Y + 1e-6f)
            finger = next
        }

        val moved = LikeSpot.wander(center, center, random)
        assertTrue(abs(moved.x - center.x) <= LikeSpot.WANDER_X + 1e-6f)
        assertTrue(abs(moved.y - center.y) <= LikeSpot.WANDER_Y + 1e-6f)
        assertTrue("一下一下点时挪得比连点时的抖动大", LikeSpot.WANDER_X > LikeSpot.JITTER_X * 3)
    }

    // ------------------------------------------------------------------ 连点

    @Test
    fun `a burst is 50 to 100 quick taps unless the plan says otherwise`() {
        val bursts = mixedRuns.flatten().filterIsInstance<LikeStep.Burst>()
        assertTrue("样本里应该有不少轮连点", bursts.size > 100)
        for (burst in bursts) {
            assertTrue("taps=${burst.taps}", burst.taps in 50..100)
            assertEquals(burst.taps - 1, burst.gapsMs.size)
            assertTrue(
                "每个间隔都要短到还算连在一起的点击",
                burst.gapsMs.all { it in LikeRhythm.BURST_MIN_GAP_MS..LikeRhythm.BURST_MAX_GAP_MS },
            )
        }
        assertTrue("有的轮点得少，有的轮点得多", bursts.minOf { it.taps } < 60 && bursts.maxOf { it.taps } > 90)

        val small = steps(seed = 2, count = 300, pace(burstMin = 12, burstMax = 20)).filterIsInstance<LikeStep.Burst>()
        assertTrue(small.isNotEmpty() && small.all { it.taps in 12..20 })

        val swapped = steps(seed = 2, count = 300, pace(burstMin = 200, burstMax = 150)).filterIsInstance<LikeStep.Burst>()
        assertTrue("两头填反了也照常", swapped.isNotEmpty() && swapped.all { it.taps in 150..200 })
    }

    @Test
    fun `a burst is tapped out in short runs that each make whole double-taps`() {
        val random = Random(21)
        val bursts = mixedRuns.flatten().filterIsInstance<LikeStep.Burst>()
        for (burst in bursts) {
            assertEquals("一轮点双数下，不留落单的一下", 0, burst.taps % 2)
            val runs = burst.runs(random)
            assertTrue("每段两下或四下：${runs.map { it.taps }}", runs.all { it.taps == 2 || it.taps == 4 })
            assertEquals(burst.taps, runs.sumOf { it.taps })
            assertEquals(0L, runs.first().pauseMs)
            // 切完之后间隔一个不多一个不少，顺序也不变
            val rebuilt = runs.flatMapIndexed { index, run ->
                (if (index == 0) emptyList() else listOf(run.pauseMs)) + run.gapsMs
            }
            assertEquals(burst.gapsMs, rebuilt)
            // 一段就是一个手势，要远远短于手势的超时（2.5 秒）；按下最长按 70 毫秒算
            assertTrue(runs.all { it.gapsMs.sum() + it.taps * 70 < 1_500 })
        }
        assertTrue("两下的和四下的都有", bursts.flatMap { it.runs(random) }.map { it.taps }.toSet() == setOf(2, 4))

        // 方案里只能填出单数时（比如 51–51），也不点落单的一下
        val forced = steps(seed = 4, count = 200, pace(burstMin = 51, burstMax = 51)).filterIsInstance<LikeStep.Burst>()
        assertTrue(forced.isNotEmpty() && forced.all { it.taps == 50 })
        // 就算拿到一轮单数的，最后一段也会并成三下或五下
        val odd = LikeStep.Burst(List(8) { 100L })
        repeat(50) {
            val runs = odd.runs(random)
            assertEquals(9, runs.sumOf { it.taps })
            assertTrue(runs.all { it.taps >= 2 })
        }
    }

    @Test
    fun `bursts are not machine-regular`() {
        val bursts = mixedRuns.flatten().filterIsInstance<LikeStep.Burst>()
        for (burst in bursts) {
            assertTrue("一轮里的间隔不能都一样", burst.gapsMs.toSet().size > 10)
        }
        val tempos = bursts.map { it.gapsMs.average() }
        assertTrue("每轮手速不一样", tempos.max() - tempos.min() > 30)
        val slowing = bursts.count { burst ->
            val half = burst.gapsMs.size / 2
            burst.gapsMs.drop(half).average() > burst.gapsMs.take(half).average()
        }
        assertTrue("多数轮点到后面会慢下来", slowing > bursts.size * 0.6)
    }

    @Test
    fun `a round of bursting takes about as long as a person would need`() {
        val bursts = mixedRuns.flatten().filterIsInstance<LikeStep.Burst>()
        // 每一下按下大约 60 毫秒，加上间隔：一秒五六下，一轮十来秒
        val seconds = bursts.map { (it.gapsMs.sum() + it.taps * 60) / 1000.0 }
        assertTrue("最快的一轮 ${seconds.min()} 秒", seconds.min() > 5)
        assertTrue("最慢的一轮 ${seconds.max()} 秒", seconds.max() < 30)
    }

    @Test
    fun `after a burst comes a breather and then one-by-one likes`() {
        for (run in mixedRuns + runs(LikeStyle.EAGER)) {
            for ((index, step) in run.withIndex()) {
                if (step !is LikeStep.Burst || index + 2 >= run.size) continue
                val breather = run[index + 1]
                assertTrue("连点完先歇一下", breather is LikeStep.Rest)
                assertTrue((breather as LikeStep.Rest).ms in 2_000 until 20_000)
                assertTrue("歇完是一下一下地点", run[index + 2] is LikeStep.Singles)
            }
        }
    }

    // ------------------------------------------------------------------ 一下一下点

    @Test
    fun `one-by-one likes follow the rate set in the plan`() {
        val singles = steps(seed = 3, count = 400).filterIsInstance<LikeStep.Singles>()
        assertTrue(singles.size > 100)
        // 每分钟 20–50 次，平均间隔 1.2–3 秒；单次间隔在平均值的 0.5–1.5 倍之间浮动
        for (step in singles) {
            assertTrue(step.gapsMs.isNotEmpty())
            assertTrue("${step.gapsMs}", step.gapsMs.all { it in 600..4_500 })
        }
        val overall = singles.flatMap { it.gapsMs }.average()
        assertTrue("整体平均间隔 $overall", overall in 1_300.0..2_600.0)

        val fast = steps(seed = 3, count = 200, pace(likeMin = 60, likeMax = 60)).filterIsInstance<LikeStep.Singles>()
        assertTrue(fast.flatMap { it.gapsMs }.all { it in 500..1_500 })

        val slow = steps(seed = 3, count = 200, pace(likeMin = 1, likeMax = 1)).filterIsInstance<LikeStep.Singles>()
        assertTrue("一分钟一次：每一段至少点一下，最长的一段（90 秒）点两下", slow.all { it.gapsMs.size in 1..2 })
        assertTrue(slow.flatMap { it.gapsMs }.all { it in 30_000..90_000 })

        val swapped = steps(seed = 3, count = 100, pace(likeMin = 50, likeMax = 20)).filterIsInstance<LikeStep.Singles>()
        assertTrue("范围填反了也照常", swapped.flatMap { it.gapsMs }.all { it in 600..4_500 })
    }

    // ------------------------------------------------------------------ 三种节奏

    @Test
    fun `the default rhythm mixes bursts, slow likes and pauses`() {
        assertEquals(LikeStyle.MIXED, PlanConfig().likeStyle)
        val all = mixedRuns.flatten()
        val bursts = all.count { it is LikeStep.Burst }
        val singles = all.count { it is LikeStep.Singles }
        val longPauses = all.count { it is LikeStep.Rest && it.ms >= 20_000 }
        assertTrue("连点和慢点都要有", bursts > 0 && singles > bursts)
        assertTrue("偶尔会放下手看一会儿", longPauses > 0)
        for (run in mixedRuns) {
            assertFalse(run.zipWithNext().any { (a, b) -> a is LikeStep.Burst && b is LikeStep.Burst })
        }
        val openings = (1..200).map { steps(it, 1).single() }
        assertTrue("有人一进来就连点", openings.any { it is LikeStep.Burst })
        assertTrue("更多的人先点几下", openings.count { it is LikeStep.Singles } > openings.count { it is LikeStep.Burst })
        assertTrue("开场的慢点比平时短", openings.filterIsInstance<LikeStep.Singles>().all { it.gapsMs.sum() < 45_000 })
    }

    @Test
    fun `the one-by-one rhythm never bursts`() {
        val all = runs(LikeStyle.STEADY).flatten()
        assertTrue(all.none { it is LikeStep.Burst })
        assertTrue("绝大部分时间在点", all.count { it is LikeStep.Singles } > all.size * 0.8)
        assertTrue("偶尔停下来看一会儿", all.any { it is LikeStep.Rest })
        assertTrue(all.filterIsInstance<LikeStep.Rest>().all { it.ms in 10_000 until 40_000 })
    }

    @Test
    fun `the eager rhythm bursts far more often than the default`() {
        // 按时间算：每分钟来几轮连点（每一下按下加上手势往返大约 90 毫秒）
        fun burstsPerMinute(style: LikeStyle): Double {
            val all = runs(style).flatten()
            val ms = all.sumOf { step ->
                when (step) {
                    is LikeStep.Burst -> step.gapsMs.sum() + step.taps * 90L
                    is LikeStep.Singles -> step.gapsMs.sum()
                    is LikeStep.Rest -> step.ms
                }
            }
            return all.count { it is LikeStep.Burst } / (ms / 60_000.0)
        }
        val eagerRate = burstsPerMinute(LikeStyle.EAGER)
        val mixedRate = burstsPerMinute(LikeStyle.MIXED)
        assertTrue("连点为主 $eagerRate 轮/分，连点 + 慢点 $mixedRate 轮/分", eagerRate > mixedRate * 2)

        val eager = runs(LikeStyle.EAGER)
        for (run in eager) {
            assertFalse("再猛也不会两轮连着来", run.zipWithNext().any { (a, b) -> a is LikeStep.Burst && b is LikeStep.Burst })
        }
        val between = eager.flatMap { run -> run.drop(1).filterIsInstance<LikeStep.Singles>() }
        assertTrue("两轮连点之间慢点的那一阵很短", between.map { it.gapsMs.sum() }.average() < 30_000)
    }

    @Test
    fun `switching rhythm in the plan takes effect on the next step`() {
        val rhythm = LikeRhythm(Random(9))
        repeat(50) { rhythm.next(pace(LikeStyle.EAGER)) }
        // 就算上一步正好是连点，接下来也只会是歇一下、然后慢慢点
        val after = List(200) { rhythm.next(pace(LikeStyle.STEADY)) }
        assertTrue(after.none { it is LikeStep.Burst })
    }
}
