package com.livehelper.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livehelper.app.data.CommentMode
import com.livehelper.app.ui.components.Caption
import com.livehelper.app.ui.components.CardBox
import com.livehelper.app.ui.components.CardDivider
import com.livehelper.app.ui.components.LhTextField
import com.livehelper.app.ui.components.ListIcon
import com.livehelper.app.ui.components.NumberInput
import com.livehelper.app.ui.components.PageHead
import com.livehelper.app.ui.components.PrimaryButton
import com.livehelper.app.ui.components.SectionLabel
import com.livehelper.app.ui.components.SparkIcon
import com.livehelper.app.ui.theme.Palette

@Composable
fun PlanScreen(viewModel: MainViewModel) {
    val draft = viewModel.draft
    val focusManager = LocalFocusManager.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 17.dp, end = 17.dp, top = 8.dp, bottom = 15.dp),
    ) {
        PageHead("评论方案", "本场配置")

        SectionLabel("评论来源", topMargin = 1.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeCard(
                title = "词库随机",
                hint = "抽取已有评论",
                selected = draft.mode == CommentMode.WORDS,
                icon = { ListIcon(Palette.Purple) },
                modifier = Modifier.weight(1f),
                onSelect = { viewModel.editDraft { copy(mode = CommentMode.WORDS) } },
            )
            ModeCard(
                title = "AI 生成",
                hint = "DeepSeek 模型",
                selected = draft.mode == CommentMode.AI,
                icon = { SparkIcon(Palette.Purple) },
                modifier = Modifier.weight(1f),
                onSelect = { viewModel.editDraft { copy(mode = CommentMode.AI) } },
            )
        }

        if (draft.mode == CommentMode.WORDS) {
            SectionLabel("词库内容")
            CardBox(Modifier.padding(bottom = 0.dp)) {
                RowLabel("评论文本", "每行一条")
                LhTextField(
                    value = draft.words,
                    onValueChange = { viewModel.editDraft { copy(words = it) } },
                    placeholder = "不错\n支持一下\n主播加油",
                    minHeight = 99.dp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Spacer(Modifier.height(9.dp))
            }
        } else {
            SectionLabel("模型配置")
            CardBox {
                RowLabel("API Key", "仅保存在本机")
                LhTextField(
                    value = draft.apiKey,
                    onValueChange = { viewModel.editDraft { copy(apiKey = it.trim()) } },
                    placeholder = "sk-...",
                    singleLine = true,
                    password = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                RowLabel("生成提示词", "会附带主播名和最近弹幕")
                LhTextField(
                    value = draft.prompt,
                    onValueChange = { viewModel.editDraft { copy(prompt = it) } },
                    minHeight = 65.dp,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Spacer(Modifier.height(9.dp))
            }
        }

        SectionLabel("发送节奏")
        CardBox {
            RhythmRow(title = "评论间隔", hint = "单位为秒") {
                StepButton("−", "减少十五秒") { viewModel.stepInterval(-1) }
                NumberInput(
                    value = draft.interval,
                    onValueChange = { viewModel.editDraft { copy(interval = it) } },
                    label = "评论间隔秒数",
                    modifier = Modifier.width(48.dp),
                )
                StepButton("+", "增加十五秒") { viewModel.stepInterval(1) }
            }
            CardDivider()
            RhythmRow(title = "点赞频率", hint = "每分钟次数范围") {
                NumberInput(
                    value = draft.likeMin,
                    onValueChange = { viewModel.editDraft { copy(likeMin = it) } },
                    label = "每分钟最少点赞次数",
                    maxDigits = 2,
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .width(44.dp),
                )
                Text("–", fontSize = 15.sp, color = Palette.Muted)
                NumberInput(
                    value = draft.likeMax,
                    onValueChange = { viewModel.editDraft { copy(likeMax = it) } },
                    label = "每分钟最多点赞次数",
                    maxDigits = 2,
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .width(44.dp),
                )
            }
        }

        PrimaryButton(
            "保存方案",
            Modifier
                .padding(top = 15.dp)
                .fillMaxWidth(),
        ) {
            focusManager.clearFocus()
            viewModel.savePlan()
        }
        val notice = viewModel.planNotice
        Text(
            notice?.text.orEmpty(),
            fontSize = 12.sp,
            color = if (notice?.isError == true) Palette.Error else Color(0xFF594187),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 17.dp)
                .padding(top = 6.dp),
        )
    }
}

/** 评论来源的二选一卡片。 */
@Composable
private fun ModeCard(
    title: String,
    hint: String,
    selected: Boolean,
    icon: @Composable () -> Unit,
    modifier: Modifier,
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .heightIn(min = 82.dp)
            .clip(shape)
            .background(if (selected) Palette.Tint else Color.White)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) Color(0xFF9173D0) else Palette.Line, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 11.dp)) {
            Box(Modifier.height(17.dp), contentAlignment = Alignment.CenterStart) { icon() }
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Caption(hint, Modifier.padding(top = 3.dp))
        }
        // 右上角的单选圆点
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = 10.dp)
                .size(13.dp)
                .clip(CircleShape)
                .background(if (selected) Color(0xFFEBE5F7) else Color.Transparent)
                .border(1.5.dp, if (selected) Palette.Purple else Color(0xFFC7C1D0), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Palette.Purple),
                )
            }
        }
    }
}

@Composable
private fun RowLabel(title: String, note: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (note != null) Text(note, fontSize = 11.sp, color = Palette.Muted)
    }
}

/** 「发送节奏」里的一行：左边标题说明，右边是带描边的数字控件。 */
@Composable
private fun RhythmRow(title: String, hint: String, control: @Composable () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .weight(1f)
                .padding(end = 6.dp),
        ) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Caption(hint, Modifier.padding(top = 4.dp))
        }
        Row(
            Modifier
                .clip(shape)
                .background(Color(0xFFFAF9FD))
                .border(1.dp, Palette.Line, shape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            control()
        }
    }
}

@Composable
private fun StepButton(symbol: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 32.dp, height = 43.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, fontSize = 19.sp, color = Palette.Purple)
    }
}
