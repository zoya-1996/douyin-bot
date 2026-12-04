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
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.livehelper.app.core.LikeSpot
import com.livehelper.app.core.PromptTemplates
import com.livehelper.app.core.SessionStart
import com.livehelper.app.data.CommentMode
import com.livehelper.app.data.LikeStyle
import com.livehelper.app.ui.components.Caption
import com.livehelper.app.ui.components.CardBox
import com.livehelper.app.ui.components.CardDivider
import com.livehelper.app.ui.components.ChoiceChip
import com.livehelper.app.ui.components.LhSwitch
import com.livehelper.app.ui.components.LhTextField
import com.livehelper.app.ui.components.ListIcon
import com.livehelper.app.ui.components.NumberInput
import com.livehelper.app.ui.components.PageHead
import com.livehelper.app.ui.components.PrimaryButton
import com.livehelper.app.ui.components.SecondaryButton
import com.livehelper.app.ui.components.SectionLabel
import com.livehelper.app.ui.components.SparkIcon
import com.livehelper.app.ui.theme.Palette

@Composable
fun PlanScreen(viewModel: MainViewModel, onOpenTab: (Tab) -> Unit) {
    val draft = viewModel.draft
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    // 「保存并开始」保存之后接着做的事。还没开无障碍服务时开始不了，带去工作台开启
    val start = rememberSessionStarter(viewModel, Tab.PLAN, onNeedsService = { onOpenTab(Tab.DESK) })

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
                RowLabel("生成提示词", "选一个模板，或自己写")
                val template = PromptTemplates.matching(draft.prompt)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (option in PromptTemplates.all) {
                        ChoiceChip(option.label, selected = option == template, modifier = Modifier.weight(1f)) {
                            viewModel.applyTemplate(option)
                        }
                    }
                }
                LhTextField(
                    value = draft.prompt,
                    onValueChange = { viewModel.editDraft { copy(prompt = it) } },
                    minHeight = 65.dp,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Caption(
                    "生成时会自动附上直播间里的实际内容：讲解中的商品、主播刚说的话（需开启下面的「结合主播语音」）、最近弹幕。主播名和观众昵称不会交给 AI，并且固定要求评论像平时聊天一样直接说事：不提任何人的名字，也不带「主播」这类称呼，不用自己再写。",
                    Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 11.dp),
                )
            }
            VoiceCard(viewModel)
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
        }

        SectionLabel("自动点赞")
        CardBox {
            ToggleRow(
                title = "自动点赞",
                hint = "点「开始」时一起打开；直播中可以在工作台临时关掉",
                checked = draft.autoLike,
                onCheckedChange = { viewModel.editDraft { copy(autoLike = it) } },
            )
            CardDivider()
            RowLabel("点赞节奏")
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (style in LikeStyle.entries) {
                    ChoiceChip(style.label, selected = style == draft.likeStyle, modifier = Modifier.weight(1f)) {
                        viewModel.editDraft { copy(likeStyle = style) }
                    }
                }
            }
            Caption(
                draft.likeStyle.hint,
                Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 11.dp),
            )
            CardDivider()
            RhythmRow(title = "点赞频率", hint = "一下一下点时，每分钟几次") {
                RangeInputs(
                    low = draft.likeMin,
                    high = draft.likeMax,
                    onLow = { viewModel.editDraft { copy(likeMin = it) } },
                    onHigh = { viewModel.editDraft { copy(likeMax = it) } },
                    lowLabel = "每分钟最少点赞次数",
                    highLabel = "每分钟最多点赞次数",
                    maxDigits = 2,
                )
            }
            if (draft.likeStyle != LikeStyle.STEADY) {
                CardDivider()
                RhythmRow(title = "连点每轮", hint = "一轮连着点多少下") {
                    RangeInputs(
                        low = draft.burstMin,
                        high = draft.burstMax,
                        onLow = { viewModel.editDraft { copy(burstMin = it) } },
                        onHigh = { viewModel.editDraft { copy(burstMax = it) } },
                        lowLabel = "连点一轮最少次数",
                        highLabel = "连点一轮最多次数",
                        maxDigits = 3,
                    )
                }
            }
            CardDivider()
            RowLabel("点赞位置", "点预览图可以自己定")
            val spot = LikeSpot.Spot(draft.likeX, draft.likeY)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (preset in LikeSpot.PRESETS) {
                    ChoiceChip(preset.label, selected = preset.spot == spot, modifier = Modifier.weight(1f)) {
                        viewModel.editDraft { copy(likeX = preset.spot.x, likeY = preset.spot.y) }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LikeSpotPicker(spot, onPick = { viewModel.editDraft { copy(likeX = it.x, likeY = it.y) } })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Caption("橙色方块是点赞会落到的地方，点一下预览图就能挪过去。")
                    Caption("不连麦、两人连麦：用「左侧」，两人连麦时主播在左半边。")
                    Caption("多人连麦：看主播在哪一格，把方块放进那一格里。")
                    Caption("点到别人的画面会弹出资料卡，这时会自动停手；连着 3 次就关掉自动点赞。")
                }
            }
        }

        SectionLabel("直播间")
        CardBox {
            RowLabel("直播间链接", "可留空")
            LhTextField(
                value = draft.roomLink,
                onValueChange = { viewModel.editDraft { copy(roomLink = it) } },
                placeholder = "https://v.douyin.com/… 或房间号",
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Caption(
                "粘贴直播间的分享链接或房间号，开始时直接跳进去；留空则只打开抖音，由你自己进入直播间。" +
                    "抖音里已经停在某个直播间时就在那里开始，改了链接才会换过去。",
                Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 11.dp),
            )
        }

        Row(
            Modifier
                .padding(top = 15.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryButton("仅保存", Modifier.weight(1f)) {
                focusManager.clearFocus()
                viewModel.savePlan()
            }
            PrimaryButton("保存并开始", Modifier.weight(1.8f)) {
                focusManager.clearFocus()
                if (viewModel.savePlan()) start()
            }
        }
        Caption(
            "「保存并开始」会" +
                SessionStart.describe(
                    autoLike = draft.autoLike,
                    jumpsToLink = SessionStart.jumpsToLink(
                        roomLink = draft.roomLink,
                        inRoom = runtime.roomAttached,
                        linkJustChanged = viewModel.roomLinkChanged || draft.roomLink.trim() != config.roomLink,
                    ),
                    inRoom = runtime.roomAttached,
                ) + "。",
            Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp),
        )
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
internal fun RowLabel(title: String, note: String? = null) {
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

/** 「发送节奏」里带开关的一行，排版和 [RhythmRow] 对齐。 */
@Composable
private fun ToggleRow(title: String, hint: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 7.dp, top = 9.dp, bottom = 9.dp),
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
        LhSwitch(checked, onCheckedChange, label = title)
    }
}

/** 「最少 – 最多」两个数字框，放在 [RhythmRow] 右边。 */
@Composable
private fun RangeInputs(
    low: String,
    high: String,
    onLow: (String) -> Unit,
    onHigh: (String) -> Unit,
    lowLabel: String,
    highLabel: String,
    maxDigits: Int,
) {
    val box = Modifier
        .padding(vertical = 10.dp)
        .width(if (maxDigits > 2) 50.dp else 44.dp)
    NumberInput(value = low, onValueChange = onLow, label = lowLabel, maxDigits = maxDigits, modifier = box)
    Text("–", fontSize = 15.sp, color = Palette.Muted)
    NumberInput(value = high, onValueChange = onHigh, label = highLabel, maxDigits = maxDigits, modifier = box)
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
