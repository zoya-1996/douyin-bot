package com.livehelper.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// 设计稿里的图标都是用线条拼出来的，这里同样用 Canvas 画，不依赖图标库或特殊字符。

/** 评论气泡。 */
@Composable
fun ChatIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier.size(size)) {
        val stroke = 1.7.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val left = stroke / 2
        val top = h * 0.12f
        val right = w - stroke / 2
        val bottom = h * 0.74f
        val corner = minOf(4.5.dp.toPx(), (bottom - top) / 2)
        val bubble = Path().apply {
            moveTo(left + corner, top)
            lineTo(right - corner, top)
            arcTo(Rect(right - 2 * corner, top, right, top + 2 * corner), -90f, 90f, false)
            lineTo(right, bottom - corner)
            arcTo(Rect(right - 2 * corner, bottom - 2 * corner, right, bottom), 0f, 90f, false)
            lineTo(w * 0.50f, bottom)
            lineTo(w * 0.25f, h * 0.95f)
            lineTo(w * 0.28f, bottom)
            lineTo(left + corner, bottom)
            arcTo(Rect(left, bottom - 2 * corner, left + 2 * corner, bottom), 90f, 90f, false)
            lineTo(left, top + corner)
            arcTo(Rect(left, top, left + 2 * corner, top + 2 * corner), 180f, 90f, false)
            close()
        }
        drawPath(bubble, color, style = Stroke(stroke, join = StrokeJoin.Round))
    }
}

/** 点赞的空心爱心。 */
@Composable
fun HeartIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val heart = Path().apply {
            moveTo(12f * s, 20.5f * s)
            cubicTo(12f * s, 20.5f * s, 3.2f * s, 14.6f * s, 3.2f * s, 8.7f * s)
            cubicTo(3.2f * s, 5.8f * s, 5.5f * s, 3.9f * s, 8f * s, 3.9f * s)
            cubicTo(9.7f * s, 3.9f * s, 11.2f * s, 4.9f * s, 12f * s, 6.3f * s)
            cubicTo(12.8f * s, 4.9f * s, 14.3f * s, 3.9f * s, 16f * s, 3.9f * s)
            cubicTo(18.5f * s, 3.9f * s, 20.8f * s, 5.8f * s, 20.8f * s, 8.7f * s)
            cubicTo(20.8f * s, 14.6f * s, 12f * s, 20.5f * s, 12f * s, 20.5f * s)
            close()
        }
        drawPath(heart, color, style = Stroke(1.7.dp.toPx(), join = StrokeJoin.Round))
    }
}

/** 系统提示：圆圈里一个 i。 */
@Composable
fun InfoIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier.size(size)) {
        val stroke = 1.5.dp.toPx()
        val radius = this.size.minDimension / 2 - stroke / 2
        drawCircle(color, radius, style = Stroke(stroke))
        val cx = center.x
        drawCircle(color, stroke * 0.62f, Offset(cx, center.y - radius * 0.48f))
        drawLine(
            color,
            Offset(cx, center.y - radius * 0.12f),
            Offset(cx, center.y + radius * 0.52f),
            stroke,
            StrokeCap.Round,
        )
    }
}

/** 底部导航「工作台」：四宫格。 */
@Composable
fun DeskIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size)) {
        val stroke = 1.5.dp.toPx()
        val cell = this.size.width * 0.40f
        val far = this.size.width - cell
        val inner = Size(cell - stroke, cell - stroke)
        val square = CornerRadius(2.dp.toPx())
        drawRoundRect(color, Offset(stroke / 2, stroke / 2), inner, square, style = Stroke(stroke))
        drawRoundRect(color, Offset(far + stroke / 2, stroke / 2), inner, CornerRadius(cell / 2), style = Stroke(stroke))
        drawRoundRect(color, Offset(stroke / 2, far + stroke / 2), inner, square, style = Stroke(stroke))
        drawRoundRect(
            color,
            Offset(far + cell * 0.22f, far + cell * 0.22f),
            Size(cell * 0.56f, cell * 0.56f),
            CornerRadius(1.dp.toPx()),
        )
    }
}

/** 底部导航「方案」：两条带滑块的调节线。 */
@Composable
fun PlanIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size)) {
        val stroke = 1.5.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val knob = Size(3.dp.toPx(), 6.5.dp.toPx())
        val round = CornerRadius(1.5.dp.toPx())
        for ((y, x) in listOf(h * 0.28f to w * 0.30f, h * 0.72f to w * 0.68f)) {
            drawLine(color, Offset(stroke / 2, y), Offset(w - stroke / 2, y), stroke, StrokeCap.Round)
            drawRoundRect(color, Offset(x - knob.width / 2, y - knob.height / 2), knob, round)
        }
    }
}

/** 底部导航「记录」：时钟。 */
@Composable
fun ClockIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val radius = this.size.minDimension / 2 - stroke / 2
        drawCircle(color, radius, style = Stroke(stroke))
        drawLine(color, center, Offset(center.x, center.y - radius * 0.55f), stroke, StrokeCap.Round)
        drawLine(color, center, Offset(center.x + radius * 0.48f, center.y), stroke, StrokeCap.Round)
    }
}

/** 方案页「词库随机」：三行文字。 */
@Composable
fun ListIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier.size(size)) {
        val stroke = 2.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        for (fraction in listOf(0.24f, 0.50f, 0.76f)) {
            drawLine(
                color,
                Offset(stroke / 2, h * fraction),
                Offset(w * 0.78f, h * fraction),
                stroke,
                StrokeCap.Round,
            )
        }
    }
}

/** 方案页「AI 生成」：四角星。 */
@Composable
fun SparkIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 17.dp) {
    Canvas(modifier.size(size)) {
        val stroke = 1.6.dp.toPx()
        val cx = center.x
        val cy = center.y
        val reach = this.size.minDimension / 2 - stroke / 2
        val star = Path().apply {
            val pull = reach * 0.18f
            moveTo(cx, cy - reach)
            cubicTo(cx, cy - pull, cx + pull, cy, cx + reach, cy)
            cubicTo(cx + pull, cy, cx, cy + pull, cx, cy + reach)
            cubicTo(cx, cy + pull, cx - pull, cy, cx - reach, cy)
            cubicTo(cx - pull, cy, cx, cy - pull, cx, cy - reach)
            close()
        }
        drawPath(star, color, style = Stroke(stroke, join = StrokeJoin.Round))
    }
}
