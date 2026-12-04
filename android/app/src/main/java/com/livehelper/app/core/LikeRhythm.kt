package com.livehelper.app.core

import com.livehelper.app.data.LikeStyle
import com.livehelper.app.data.PlanConfig
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** 点赞节奏里的一步。 */
sealed interface LikeStep {

    /**
     * 快速连点一轮。[gapsMs] 是每一下抬手之后、下一下落指之前的间隔，所以一共点 [taps] 下。
     */
    data class Burst(val gapsMs: List<Long>) : LikeStep {
        val taps: Int get() = gapsMs.size + 1

        /**
         * 把这一轮切成几小段，每段两下或四下，一段作为一个手势一口气点完。
         *
         * 不能一下一下地分开发手势：每发一次之前都要先确认眼前还是直播间，这一来一回要花时间，
         * 两下之间一旦隔得太久，抖音就不把它们当成连在一起的点击，等于白点。放进同一个手势里，
         * 间隔由系统按毫秒执行。每段又都是双数、自己就能凑成完整的双击，所以段和段之间慢一点也不要紧。
         * 段也不能太长：万一点出了弹窗，要到这一段点完才发现得了。
         */
        fun runs(random: Random = Random.Default): List<TapRun> {
            val runs = ArrayList<TapRun>()
            var done = 0
            while (done < taps) {
                val left = taps - done
                var size = min(left, if (random.nextFloat() < SHORT_RUN_SHARE) 2 else 4)
                if (left - size == 1) size = left // 不留下落单的一下
                runs += TapRun(
                    pauseMs = if (done == 0) 0L else gapsMs[done - 1],
                    gapsMs = gapsMs.subList(done, done + size - 1).toList(),
                )
                done += size
            }
            return runs
        }

        private companion object {
            const val SHORT_RUN_SHARE = 0.35f
        }
    }

    /** 一下一下地点，每一下是一次双击。[gapsMs] 是每次双击之前等多久。 */
    data class Singles(val gapsMs: List<Long>) : LikeStep

    /** 停一会儿不点。 */
    data class Rest(val ms: Long) : LikeStep
}

/**
 * 连点里一口气点下去的一小段。[pauseMs] 是和上一段之间隔多久，[gapsMs] 是这一段里相邻两下之间的间隔。
 */
data class TapRun(val pauseMs: Long, val gapsMs: List<Long>) {
    val taps: Int get() = gapsMs.size + 1
}

/** 方案里和点赞节奏有关的几项：选的哪种节奏、一下一下点时每分钟几次、连点一轮多少下。 */
data class LikePace(val style: LikeStyle, val perMinute: IntRange, val burstTaps: IntRange) {
    companion object {
        fun of(config: PlanConfig): LikePace = LikePace(
            style = config.likeStyle,
            perMinute = range(config.likeMin, config.likeMax, atLeast = 1),
            burstTaps = range(config.burstMin, config.burstMax, atLeast = 2),
        )

        /** 两头填反了也认，并且不让它小于 [atLeast]。 */
        private fun range(a: Int, b: Int, atLeast: Int): IntRange {
            val low = max(atLeast, min(a, b))
            return low..max(low, max(a, b))
        }
    }
}

/**
 * 像真人那样点赞的节奏，而不是每分钟匀速点固定的次数。按方案里选的 [LikeStyle]：
 *
 * - 一下一下点：只有慢点，快慢按「点赞频率」，偶尔停下来看一会儿。
 * - 连点 + 慢点：来劲了就快速连点一轮，歇几秒，再一下一下地点一阵；之后可能再来一轮，
 *   可能接着慢慢点，也可能停下来看一会儿。
 * - 连点为主：同上，只是连点来得勤，慢点的那一阵很短。
 *
 * 连点时每轮手速不一样，点到后面会慢一点，偶尔顿一下；连点完一定先歇几秒，不会两轮连着来。
 * 每个间隔都不超过 [BURST_MAX_GAP_MS]：间隔再长，就不算连在一起的点击了。
 */
class LikeRhythm(private val random: Random = Random.Default) {

    private enum class Phase { BURST, CATCH_BREATH, SINGLES, LOOK_AWAY }

    /** 一种节奏的脾气：各种情况下连点的可能性有多大，慢点和停顿各持续多久。 */
    private class Mix(
        val startWithBurst: Float,
        val burstAfterSingles: Float,
        val lookAwayAfterSingles: Float,
        val burstAfterLookAway: Float,
        val singlesSeconds: IntRange,
        val lookAwayMs: LongRange,
        val longBreath: Float,
    )

    private var last: Phase? = null

    /** 下一步做什么。 */
    fun next(pace: LikePace): LikeStep {
        val mix = MIXES.getValue(pace.style)
        val phase = when (last) {
            null -> if (random.nextFloat() < mix.startWithBurst) Phase.BURST else Phase.SINGLES
            Phase.BURST -> Phase.CATCH_BREATH
            Phase.CATCH_BREATH -> Phase.SINGLES
            Phase.SINGLES -> {
                val roll = random.nextFloat()
                when {
                    roll < mix.burstAfterSingles -> Phase.BURST
                    roll < mix.burstAfterSingles + mix.lookAwayAfterSingles -> Phase.LOOK_AWAY
                    else -> Phase.SINGLES
                }
            }
            Phase.LOOK_AWAY -> if (random.nextFloat() < mix.burstAfterLookAway) Phase.BURST else Phase.SINGLES
        }
        val warmingUp = last == null
        last = phase
        return when (phase) {
            Phase.BURST -> burst(pace.burstTaps)
            Phase.CATCH_BREATH -> LikeStep.Rest(
                if (random.nextFloat() < mix.longBreath) random.nextLong(8_000, 20_000) else random.nextLong(2_000, 8_000),
            )
            Phase.SINGLES -> singles(pace.perMinute, if (warmingUp) WARM_UP_SECONDS else mix.singlesSeconds)
            Phase.LOOK_AWAY -> LikeStep.Rest(random.nextLong(mix.lookAwayMs.first, mix.lookAwayMs.last))
        }
    }

    private fun burst(size: IntRange): LikeStep.Burst {
        var taps = random.nextInt(size.first, size.last + 1)
        // 凑成双数：两下才是一次双击，不留落单的一下（单独的一下在连麦画面上会点开资料卡）
        if (taps % 2 == 1) taps = if (taps < size.last) taps + 1 else max(2, taps - 1)
        val tempo = random.nextInt(75, 126) // 这一轮的基本手速
        val fatigue = random.nextDouble(0.0, 0.35) // 点到最后比开头慢多少
        return LikeStep.Burst(
            List(taps - 1) { index ->
                val tired = 1 + fatigue * index / max(1, taps - 1)
                var gap = tempo * tired * random.nextDouble(0.75, 1.30)
                if (random.nextFloat() < 0.05f) gap += random.nextInt(50, 90) // 偶尔顿一下
                gap.toLong().coerceIn(BURST_MIN_GAP_MS, BURST_MAX_GAP_MS)
            },
        )
    }

    private fun singles(rate: IntRange, seconds: IntRange): LikeStep.Singles {
        // 两个均匀随机数取平均：多数时候落在范围中间，偶尔偏快或偏慢
        val spread = (rate.last - rate.first) * (random.nextDouble() + random.nextDouble()) / 2
        val perMinute = rate.first + spread.roundToInt()
        val duration = random.nextInt(seconds.first, seconds.last + 1)
        val count = max(1, (perMinute * duration / 60.0).roundToInt())
        val average = 60_000.0 / perMinute
        return LikeStep.Singles(
            List(count) { (average * (0.5 + random.nextDouble())).toLong().coerceAtLeast(SINGLE_MIN_GAP_MS) },
        )
    }

    companion object {
        const val BURST_MIN_GAP_MS = 45L
        const val BURST_MAX_GAP_MS = 200L
        const val SINGLE_MIN_GAP_MS = 350L

        /** 刚开始的那一阵慢点比平时短：人进了直播间，先随手点几下。 */
        private val WARM_UP_SECONDS = 8..20

        private val MIXES = mapOf(
            LikeStyle.STEADY to Mix(
                startWithBurst = 0f,
                burstAfterSingles = 0f,
                lookAwayAfterSingles = 0.12f,
                burstAfterLookAway = 0f,
                singlesSeconds = 30..90,
                lookAwayMs = 10_000L..40_000L,
                longBreath = 0.25f,
            ),
            LikeStyle.MIXED to Mix(
                startWithBurst = 0.3f,
                burstAfterSingles = 0.5f,
                lookAwayAfterSingles = 0.15f,
                burstAfterLookAway = 0.5f,
                singlesSeconds = 30..90,
                lookAwayMs = 20_000L..90_000L,
                longBreath = 0.25f,
            ),
            LikeStyle.EAGER to Mix(
                startWithBurst = 0.6f,
                burstAfterSingles = 0.85f,
                lookAwayAfterSingles = 0.05f,
                burstAfterLookAway = 0.8f,
                singlesSeconds = 10..30,
                lookAwayMs = 10_000L..40_000L,
                longBreath = 0.1f,
            ),
        )
    }
}
