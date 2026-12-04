package com.livehelper.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.livehelper.app.core.SessionStart
import com.livehelper.app.service.AccessibilitySetup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livehelper.app.data.EventKind
import com.livehelper.app.data.RoomPhase
import com.livehelper.app.data.phase
import com.livehelper.app.ui.components.Caption
import com.livehelper.app.ui.components.CardBox
import com.livehelper.app.ui.components.CardDivider
import com.livehelper.app.ui.components.ChatIcon
import com.livehelper.app.ui.components.HeartIcon
import com.livehelper.app.ui.components.InfoIcon
import com.livehelper.app.ui.components.LhSwitch
import com.livehelper.app.ui.components.PageHead
import com.livehelper.app.ui.components.PillButton
import com.livehelper.app.ui.components.SectionLabel
import com.livehelper.app.ui.theme.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun DeskScreen(viewModel: MainViewModel, onOpenTab: (Tab) -> Unit) {
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val events by viewModel.events.collectAsStateWithLifecycle()
    val listening by viewModel.listening.collectAsStateWithLifecycle()
    val audioSilent by viewModel.audioSilent.collectAsStateWithLifecycle()
    // 方案里开了「结合主播语音」时，打开自动评论前先请用户授权收听直播声音
    val requestCapture = rememberCaptureRequester(
        onGranted = viewModel::enableCommentWithAudio,
        onDenied = viewModel::enableCommentWithoutAudio,
    )
    // 「开始」：和方案页的「保存并开始」是同一套动作，只是不用先保存
    val start = rememberSessionStarter(viewModel, Tab.DESK)
    val context = LocalContext.current
    var showGuide by rememberSaveable { mutableStateOf(false) }
    // 从系统设置回来时重新查一次：开关开着但服务没连上，多半是被系统清理了
    var enabledInSettings by remember { mutableStateOf(AccessibilitySetup.isEnabledInSettings(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        enabledInSettings = AccessibilitySetup.isEnabledInSettings(context)
    }

    val phase = runtime.phase
    val lastComment = remember(events) { events.firstOrNull { it.kind == EventKind.COMMENT } }
    val roomTitle = if (runtime.host.isEmpty()) "抖音直播间" else "${runtime.host}的直播间"

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 17.dp, end = 17.dp, top = 8.dp, bottom = 15.dp),
    ) {
        PageHead(
            "直播工作台",
            when (phase) {
                RoomPhase.NO_SERVICE -> "服务未开启"
                RoomPhase.WAITING -> "等待直播间"
                RoomPhase.LIVE -> "已接入直播间"
                RoomPhase.BACKGROUND -> "互动已暂停"
            },
        )

        HeroCard(
            live = phase == RoomPhase.LIVE,
            status = when (phase) {
                RoomPhase.NO_SERVICE -> "未开启无障碍服务"
                RoomPhase.WAITING -> "等待进入直播间"
                RoomPhase.LIVE -> "直播中"
                RoomPhase.BACKGROUND -> "直播间在后台"
            },
            title = when (phase) {
                RoomPhase.NO_SERVICE -> "等待授权"
                RoomPhase.WAITING -> "尚未进入直播间"
                else -> roomTitle
            },
            subtitle = when (phase) {
                RoomPhase.NO_SERVICE -> "开启后才能在直播间内自动操作"
                RoomPhase.WAITING -> "进入抖音直播间后自动接入"
                RoomPhase.LIVE -> if (runtime.host.isEmpty()) "已接入当前直播间" else "@${runtime.host}"
                RoomPhase.BACKGROUND -> "返回抖音后继续互动"
            },
            comments = runtime.sessionComments,
            likes = runtime.sessionLikes,
            animated = phase == RoomPhase.LIVE && (runtime.commentEnabled || runtime.likeEnabled),
        )

        when (phase) {
            RoomPhase.NO_SERVICE -> if (enabledInSettings) {
                SetupCard(
                    title = "服务已开启但没有运行",
                    hint = "多半是被系统清理了，把开关关掉再重新打开一次",
                    action = "去处理",
                    onAction = { showGuide = true },
                )
            } else {
                SetupCard(
                    title = "开启无障碍服务",
                    hint = "用于在直播间内点击、输入和点赞",
                    action = "去开启",
                    onAction = { showGuide = true },
                )
            }
            RoomPhase.WAITING, RoomPhase.BACKGROUND -> when {
                // 两个开关都关着：一键按方案开始
                !runtime.commentEnabled && !runtime.likeEnabled -> SetupCard(
                    title = "开始互动",
                    hint = SessionStart.describe(
                        autoLike = config.autoLike,
                        jumpsToLink = SessionStart.jumpsToLink(
                            roomLink = config.roomLink,
                            inRoom = runtime.roomAttached,
                            linkJustChanged = viewModel.roomLinkChanged,
                        ),
                        inRoom = runtime.roomAttached,
                    ),
                    action = "开始",
                    onAction = start,
                )
                // 互动已经开着（刚点过开始，或者手动开了开关），只差人回到直播间：开关保持原样
                phase == RoomPhase.WAITING -> SetupCard(
                    title = "进入直播间",
                    hint = "互动已开启，进入抖音直播间后自动开始",
                    action = "打开抖音",
                    onAction = viewModel::openDouyin,
                )
                else -> SetupCard(
                    title = "返回直播间",
                    hint = "直播间回到前台后才会继续评论和点赞",
                    action = "返回抖音",
                    onAction = viewModel::returnToDouyin,
                )
            }
            RoomPhase.LIVE -> Unit
        }

        // 这里的「开始」和开关用的都是保存过的方案；方案页改了没保存的话，在这里提醒一下
        val unsavedPlan = viewModel.draft != PlanDraft.from(config)
        SectionLabel("互动控制", action = if (unsavedPlan) "方案有修改未保存 ›" else "编辑方案 ›") {
            onOpenTab(Tab.PLAN)
        }
        CardBox {
            ControlRow(
                title = "自动评论",
                description = when {
                    runtime.generating -> "AI 生成中…"
                    listening && audioSilent -> "${config.mode.label} · ${config.intervalSec} 秒/条 · 没录到直播声音"
                    listening -> "${config.mode.label} · ${config.intervalSec} 秒/条 · 参考主播语音"
                    else -> "${config.mode.label} · ${config.intervalSec} 秒/条"
                },
                iconBackground = Color(0xFFEFEBFC),
                icon = { ChatIcon(Palette.Purple) },
                checked = runtime.commentEnabled,
                onCheckedChange = { enabled ->
                    if (enabled && viewModel.needsAudioConsent()) {
                        requestCapture()
                    } else {
                        viewModel.setCommentEnabled(enabled)
                    }
                },
            )
            CardDivider()
            ControlRow(
                title = "自动点赞",
                description = "${config.likeStyle.label} · ${config.likeMin}–${config.likeMax} 次/分",
                iconBackground = Color(0xFFFCEDE5),
                icon = { HeartIcon(Palette.Coral) },
                checked = runtime.likeEnabled,
                onCheckedChange = viewModel::setLikeEnabled,
            )
        }
        // 「已开启…」这类提示只在开关开着时成立；开关被自动关掉（直播结束、太久没回直播间）之后不再显示
        val armed = runtime.commentEnabled || runtime.likeEnabled
        viewModel.deskNotice?.takeIf { it.isError || armed }?.let { notice ->
            Text(
                notice.text,
                fontSize = 12.sp,
                color = if (notice.isError) Palette.Error else Color(0xFF594187),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
        }

        SectionLabel("上条评论", action = "查看记录 ›") { onOpenTab(Tab.LOG) }
        LastCommentCard(
            text = lastComment?.text ?: "还没有发出评论",
            time = lastComment?.let { clockTime(it.at) } ?: "开启自动评论后会显示在这里",
            placeholder = lastComment == null,
        )
    }

    if (showGuide && phase == RoomPhase.NO_SERVICE) {
        AccessibilityGuideDialog(
            viewModel = viewModel,
            enabledButIdle = enabledInSettings,
            onDismiss = { showGuide = false },
        )
    }
}

private val clockFormat = SimpleDateFormat("HH:mm", Locale.US)

internal fun clockTime(millis: Long): String = synchronized(clockFormat) { clockFormat.format(Date(millis)) }

/** 顶部的深紫色直播卡片：状态、直播间名、本场评论 / 点赞数。 */
@Composable
private fun HeroCard(
    live: Boolean,
    status: String,
    title: String,
    subtitle: String,
    comments: Int,
    likes: Int,
    animated: Boolean,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(21.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF322750), Color(0xFF4B397C)))),
    ) {
        // 右上角的唱片纹
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width - 30.dp.toPx(), 60.dp.toPx())
            val ring = Color(0xFFB59BD7).copy(alpha = 0.28f)
            val stroke = Stroke(0.7.dp.toPx())
            val step = 8.dp.toPx()
            var radius = 4.85.dp.toPx()
            while (radius < 74.dp.toPx()) {
                drawCircle(ring, radius, center, style = stroke)
                radius += step
            }
        }
        WaveBars(
            animated = animated,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 32.dp, end = 13.dp),
        )
        Column(Modifier.padding(start = 19.dp, end = 19.dp, top = 19.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = if (live) Palette.Amber else Color(0xFFB9A9DC)
                Box(
                    Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(dot.copy(alpha = 0.09f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dot),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    status,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (live) Color(0xFFFFCFAB) else Color(0xFFD5CBE9),
                )
            }
            Text(
                title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, end = 80.dp),
            )
            Text(
                subtitle,
                fontSize = 12.sp,
                color = Color(0xFFD5CBE9),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 80.dp),
            )
            Box(
                Modifier
                    .padding(top = 15.dp, bottom = 13.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.21f)),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                Metric("本场评论", comments, "条", Modifier.weight(1f))
                Metric("本场点赞", likes, "次", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: Int, unit: String, modifier: Modifier) {
    val soft = Color(0xFFE1D9F0)
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = soft)
        Row {
            Text(
                value.toString(),
                color = Color.White,
                style = TextStyle(
                    fontSize = 33.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-1.6).sp,
                    fontFeatureSettings = "tnum",
                ),
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                unit,
                fontSize = 12.sp,
                color = soft,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .alignByBaseline(),
            )
        }
    }
}

/** 琥珀色声波条。自动互动进行中时轻微起伏。 */
@Composable
private fun WaveBars(animated: Boolean, modifier: Modifier = Modifier) {
    val heights = remember { listOf(9, 19, 32, 45, 26, 36, 16, 8) }
    val phase = if (animated) {
        val transition = rememberInfiniteTransition(label = "wave")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
            label = "wavePhase",
        )
        value
    } else {
        0f
    }
    Row(
        modifier
            .size(width = 67.dp, height = 49.dp)
            .rotate(-9f),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        heights.forEachIndexed { index, base ->
            val scale = if (animated) {
                0.74f + 0.26f * (0.5f + 0.5f * sin(2 * PI * (phase + index / 8.0)).toFloat())
            } else {
                1f
            }
            Box(
                Modifier
                    .width(5.dp)
                    .height((base * scale).dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Palette.Amber),
            )
        }
    }
}

/** 还没接入直播间时，卡片下方的下一步引导。 */
@Composable
private fun SetupCard(title: String, hint: String, action: String, onAction: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFFEEEBF6))
            .border(1.dp, Color(0xFFE5DFF0), shape)
            .padding(start = 13.dp, end = 11.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InfoIcon(Color(0xFF6A49AA), size = 18.dp)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 10.dp, end = 8.dp),
        ) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Caption(hint, Modifier.padding(top = 2.dp))
        }
        PillButton(action, onAction)
    }
}

@Composable
private fun ControlRow(
    title: String,
    description: String,
    iconBackground: Color,
    icon: @Composable () -> Unit,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .padding(start = 13.dp, end = 9.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(33.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBackground),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
        ) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Caption(description, Modifier.padding(top = 3.dp))
        }
        LhSwitch(checked, onCheckedChange, label = title)
    }
}

@Composable
private fun LastCommentCard(text: String, time: String, placeholder: Boolean) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFFEEEBF6))
            .border(1.dp, Color(0xFFE5DFF0), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "“",
            fontSize = 36.sp,
            lineHeight = 36.sp,
            fontFamily = FontFamily.Serif,
            color = Color(0xFF8A6BC7),
            modifier = Modifier.height(30.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
                color = if (placeholder) Palette.Muted else Palette.Ink,
            )
            Text(
                time,
                fontSize = 11.sp,
                color = Palette.Muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
