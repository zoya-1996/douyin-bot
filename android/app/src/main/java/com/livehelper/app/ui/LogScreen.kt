package com.livehelper.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livehelper.app.data.EventKind
import com.livehelper.app.data.LogEvent
import com.livehelper.app.ui.components.CardBox
import com.livehelper.app.ui.components.CardDivider
import com.livehelper.app.ui.components.ChatIcon
import com.livehelper.app.ui.components.HeartIcon
import com.livehelper.app.ui.components.InfoIcon
import com.livehelper.app.ui.components.PageHead
import com.livehelper.app.ui.components.SectionLabel
import com.livehelper.app.ui.theme.Palette

@Composable
fun LogScreen(viewModel: MainViewModel) {
    val events by viewModel.events.collectAsStateWithLifecycle()
    val totals by viewModel.totals.collectAsStateWithLifecycle()
    val filter = viewModel.logFilter
    val rows = remember(events, filter) {
        if (filter.kind == null) events else events.filter { it.kind == filter.kind }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 17.dp, end = 17.dp, top = 8.dp, bottom = 15.dp),
    ) {
        PageHead("互动记录", "本场直播")

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            TotalCard("累计评论", totals.comments, "条", Color(0xFFE9E3F6), Color(0xFF4E387A), Modifier.weight(1f))
            TotalCard("累计点赞", totals.likes, "次", Color(0xFFF5E7DD), Color(0xFF75472F), Modifier.weight(1f))
        }

        SectionLabel("最近动态", action = if (events.isEmpty()) null else "清空", onAction = viewModel::clearLog)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (option in LogFilter.entries) {
                FilterChip(option.label, selected = option == filter, modifier = Modifier.weight(1f)) {
                    viewModel.logFilter = option
                }
            }
        }

        CardBox {
            if (rows.isEmpty()) {
                Text(
                    if (events.isEmpty()) "还没有记录，开启自动评论或点赞后会显示在这里" else "这个分类下暂时没有记录",
                    fontSize = 13.sp,
                    color = Palette.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 26.dp),
                )
            } else {
                Column(Modifier.padding(horizontal = 13.dp, vertical = 3.dp)) {
                    rows.forEachIndexed { index, event ->
                        key(event.id) {
                            if (index > 0) CardDivider()
                            EventRow(event)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TotalCard(label: String, value: Int, unit: String, fill: Color, ink: Color, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(15.dp))
            .background(fill)
            .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 14.dp),
    ) {
        Text(label, fontSize = 12.sp, color = ink, modifier = Modifier.padding(bottom = 6.dp))
        Row {
            Text(
                value.toString(),
                color = ink,
                style = TextStyle(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-1.6).sp,
                    fontFeatureSettings = "tnum",
                ),
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                unit,
                fontSize = 12.sp,
                color = ink,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .alignByBaseline(),
            )
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val active = Color(0xFF46395D)
    Box(
        modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) active else Color.White)
            .border(1.dp, if (selected) active else Palette.Line, shape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, color = if (selected) Color.White else Palette.Ink)
    }
}

@Composable
private fun EventRow(event: LogEvent) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        val (fill, ink) = when (event.kind) {
            EventKind.COMMENT -> Color(0xFFEBE4FA) to Color(0xFF6A49AA)
            EventKind.LIKE -> Color(0xFFFAE9DF) to Color(0xFFAC5838)
            EventKind.SYSTEM -> Color(0xFFEEEDF1) to Color(0xFF62606E)
        }
        Box(
            Modifier
                .size(27.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(fill),
            contentAlignment = Alignment.Center,
        ) {
            when (event.kind) {
                EventKind.COMMENT -> ChatIcon(ink, size = 14.dp)
                EventKind.LIKE -> HeartIcon(ink, size = 17.dp)
                EventKind.SYSTEM -> InfoIcon(ink, size = 14.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    event.kind.label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    clockTime(event.at),
                    color = Palette.Muted,
                    style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                    modifier = Modifier.alignByBaseline(),
                )
            }
            Text(
                event.text,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = Color(0xFF555160),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
