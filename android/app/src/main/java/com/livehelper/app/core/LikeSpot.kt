package com.livehelper.app.core

import com.livehelper.app.data.PlanConfig
import kotlin.random.Random

/**
 * 点赞落在画面的哪里。位置都用占屏幕宽、高的比例表示。
 *
 * 方案里选一个中心点，实际落点在它周围一小块里。位置要自己选，是因为连麦时画面被分成几块，
 * 只有点在本直播间主播自己那一块上才算点赞，点到别人的画面弹出来的是对方的资料卡：
 * 两人连麦时主播在左边，多人连麦时主播在哪一格每个直播间不一样，代码里判断不出来。
 */
object LikeSpot {

    data class Spot(val x: Float, val y: Float)

    data class Preset(val label: String, val spot: Spot)

    /** 中心点可以放在这个范围里：再往上是主播栏，再往下是弹幕区和底部按钮。 */
    const val MIN_X = 0.12f
    const val MAX_X = 0.88f
    const val MIN_Y = 0.16f
    const val MAX_Y = 0.48f

    /**
     * 落点离中心最远这么多。多人连麦时一格画面大约只有屏幕宽的三分之一，
     * 这一块必须能整个落在一格里面，不能压到旁边的格子。
     */
    const val REACH_X = 0.08f
    const val REACH_Y = 0.035f

    /** 一下一下点时，每次最多挪开这么远。 */
    const val WANDER_X = 0.04f
    const val WANDER_Y = 0.02f

    /** 连点时手指几乎不动，只有这么一点抖动（1080 宽的屏幕上大约 6 个像素）。 */
    const val JITTER_X = 0.006f
    const val JITTER_Y = 0.003f

    val DEFAULT = Spot(PlanConfig.DEFAULT_LIKE_X, PlanConfig.DEFAULT_LIKE_Y)

    val PRESETS = listOf(
        Preset("左侧", DEFAULT),
        Preset("左上", Spot(0.20f, 0.20f)),
        Preset("中间", Spot(0.50f, 0.28f)),
    )

    /** 把选的位置收进允许的范围。 */
    fun clamp(spot: Spot): Spot = Spot(spot.x.coerceIn(MIN_X, MAX_X), spot.y.coerceIn(MIN_Y, MAX_Y))

    /** [center] 周围随便一处。 */
    fun fresh(center: Spot, random: Random = Random.Default): Spot = Spot(
        x = center.x + (random.nextFloat() * 2 - 1) * REACH_X,
        y = center.y + (random.nextFloat() * 2 - 1) * REACH_Y,
    )

    /** 一下一下点：手指大致还在原来那一带，挪动一点。 */
    fun wander(center: Spot, from: Spot, random: Random = Random.Default): Spot =
        move(center, from, WANDER_X, WANDER_Y, random)

    /** 连点：落在上一下旁边。 */
    fun near(center: Spot, from: Spot, random: Random = Random.Default): Spot =
        move(center, from, JITTER_X, JITTER_Y, random)

    /** 从 [from] 挪一点，但不离开 [center] 周围那一块。方案里的位置改了的话，下一下就会被拉回新的位置。 */
    private fun move(center: Spot, from: Spot, rangeX: Float, rangeY: Float, random: Random): Spot = Spot(
        x = (from.x + (random.nextFloat() * 2 - 1) * rangeX).coerceIn(center.x - REACH_X, center.x + REACH_X),
        y = (from.y + (random.nextFloat() * 2 - 1) * rangeY).coerceIn(center.y - REACH_Y, center.y + REACH_Y),
    )
}
