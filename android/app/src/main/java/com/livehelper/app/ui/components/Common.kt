package com.livehelper.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livehelper.app.ui.theme.Palette

/** 页面标题 + 右上角的状态小标签。 */
@Composable
fun PageHead(title: String, tag: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            title,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.9).sp,
            maxLines = 1,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            tag,
            fontSize = 12.sp,
            color = Palette.Muted,
            maxLines = 1,
            modifier = Modifier
                .padding(start = 8.dp)
                .border(1.dp, Palette.Line, RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 4.dp),
        )
    }
}

/** 分区标题，右侧可带一个文字链接。 */
@Composable
fun SectionLabel(
    title: String,
    action: String? = null,
    topMargin: Dp = 17.dp,
    onAction: () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 1.dp, end = 1.dp, top = topMargin, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
        if (action != null) TextLink(action, onAction)
    }
}

@Composable
fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = Palette.Purple,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
    )
}

/** 白底描边圆角卡片。 */
@Composable
fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White)
            .border(1.dp, Palette.Line, shape),
        content = content,
    )
}

@Composable
fun CardDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Palette.Hairline),
    )
}

/** 设计稿里的开关：关着是灰色小圆点，开着是紫底白点。 */
@Composable
fun LhSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val bias by animateFloatAsState(if (checked) 1f else -1f, label = "switchKnob")
    val track by animateColorAsState(if (checked) Palette.Purple else Color(0xFFE1DFE8), label = "switchTrack")
    val outline by animateColorAsState(if (checked) Palette.Purple else Color(0xFFAAA5B8), label = "switchOutline")
    val trackShape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .size(width = 48.dp, height = 44.dp)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 40.dp, height = 24.dp)
                .clip(trackShape)
                .background(track)
                .border(1.5.dp, outline, trackShape)
                .padding(horizontal = 3.5.dp),
        ) {
            Box(
                Modifier
                    .align(BiasAlignment(bias, 0f))
                    .size(if (checked) 16.dp else 14.dp)
                    .clip(CircleShape)
                    .background(if (checked) Color.White else Color(0xFF747181)),
            )
        }
    }
}

/** 一排里选一个的小圆角按钮。 */
@Composable
fun ChoiceChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
        Text(label, fontSize = 12.sp, color = if (selected) Color.White else Palette.Ink, maxLines = 1)
    }
}

/** 主按钮（紫底）。 */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .height(45.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) Palette.PurplePressed else Palette.Purple)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 次要按钮（描边）。 */
@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .height(45.dp)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, Palette.Line, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Palette.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 卡片里的小号实心按钮，例如「去开启」。 */
@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Purple)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

/** 浅灰底的输入框，聚焦时描紫边。 */
@Composable
fun LhTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    minHeight: Dp = 38.dp,
    singleLine: Boolean = false,
    password: Boolean = false,
    fontSize: TextUnit = 14.sp,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    val style = TextStyle(color = Palette.Ink, fontSize = fontSize, lineHeight = fontSize * 1.7f)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused },
        textStyle = style,
        singleLine = singleLine,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = keyboardOptions,
        cursorBrush = SolidColor(Palette.Purple),
        decorationBox = { innerTextField ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Palette.FieldFill)
                    .border(1.5.dp, if (focused) Palette.FocusRing else Color.Transparent, shape)
                    .heightIn(min = minHeight)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(placeholder, style = style.copy(color = Color(0xFF9B98A8)))
                }
                innerTextField()
            }
        },
    )
}

/** 步进器 / 范围输入里的小数字框，只接受数字。 */
@Composable
fun NumberInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    maxDigits: Int = 4,
) {
    BasicTextField(
        value = value,
        onValueChange = { typed -> onValueChange(typed.filter(Char::isDigit).take(maxDigits)) },
        modifier = modifier.semantics { contentDescription = label },
        textStyle = TextStyle(
            color = Palette.Ink,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            fontFeatureSettings = "tnum",
        ),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        cursorBrush = SolidColor(Palette.Purple),
    )
}

/** 灰色的小号说明文字。 */
@Composable
fun Caption(text: String, modifier: Modifier = Modifier, color: Color = Palette.Muted) {
    Text(
        text,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = color,
        modifier = modifier,
    )
}
