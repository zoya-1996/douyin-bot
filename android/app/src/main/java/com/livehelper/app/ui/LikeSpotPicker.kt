package com.livehelper.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.livehelper.app.core.LikeSpot
import com.livehelper.app.ui.theme.Palette

/**
 * 点赞位置的预览图：一块手机屏幕形状的小图，点一下就把点赞位置挪到那里。
 *
 * 上下两块暗的是点不到的地方（上面是主播栏，下面是弹幕区和底部按钮）；中间的竖虚线是两人连麦时
 * 左右两块画面的分界；橙色方块是点赞实际会落到的范围。
 */
@Composable
fun LikeSpotPicker(spot: LikeSpot.Spot, onPick: (LikeSpot.Spot) -> Unit, modifier: Modifier = Modifier) {
    val pick by rememberUpdatedState(onPick)
    val shape = RoundedCornerShape(10.dp)
    Canvas(
        modifier
            .size(width = 96.dp, height = 192.dp)
            .clip(shape)
            .background(Color(0xFF43376B))
            .border(1.dp, Palette.Line, shape)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    pick(LikeSpot.clamp(LikeSpot.Spot(offset.x / size.width, offset.y / size.height)))
                }
            }
            .semantics { contentDescription = "点赞位置预览图，点一下选择点赞落在哪里" },
    ) {
        val width = size.width
        val height = size.height
        val top = (LikeSpot.MIN_Y - LikeSpot.REACH_Y) * height
        val bottom = (LikeSpot.MAX_Y + LikeSpot.REACH_Y) * height

        // 点不到的两块
        val shade = Color.Black.copy(alpha = 0.42f)
        drawRect(shade, topLeft = Offset.Zero, size = Size(width, top))
        drawRect(shade, topLeft = Offset(0f, bottom), size = Size(width, height - bottom))

        // 两人连麦时左右画面的分界
        drawLine(
            color = Color.White.copy(alpha = 0.45f),
            start = Offset(width / 2, top),
            end = Offset(width / 2, bottom),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )

        // 点赞会落到的范围，和它的中心
        val reach = Size(LikeSpot.REACH_X * 2 * width, LikeSpot.REACH_Y * 2 * height)
        val corner = Offset((spot.x - LikeSpot.REACH_X) * width, (spot.y - LikeSpot.REACH_Y) * height)
        val radius = CornerRadius(2.dp.toPx())
        drawRoundRect(Palette.Amber.copy(alpha = 0.35f), topLeft = corner, size = reach, cornerRadius = radius)
        drawRoundRect(
            Palette.Amber,
            topLeft = corner,
            size = reach,
            cornerRadius = radius,
            style = Stroke(1.5.dp.toPx()),
        )
        drawCircle(Palette.Amber, radius = 2.5.dp.toPx(), center = Offset(spot.x * width, spot.y * height))
    }
}
