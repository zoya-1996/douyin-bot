package com.livehelper.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livehelper.app.ui.components.Caption
import com.livehelper.app.ui.components.CardBox
import com.livehelper.app.ui.components.LhTextField
import com.livehelper.app.ui.components.PrimaryButton
import com.livehelper.app.ui.components.TextLink
import com.livehelper.app.ui.theme.Palette

/** 进入应用前的解锁页：输入（或粘贴）授权密钥。密钥对了之后就记住，下次打开不再出现。 */
@Composable
fun UnlockScreen(viewModel: MainViewModel) {
    var input by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Fog)
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.padding(top = 40.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("直播互动助手", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Palette.Ink)
            Caption(
                "请输入授权密钥后进入",
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // ① 本机设备号：用户发给管理者，换取绑定这台手机的密钥
        CardBox {
            Column(Modifier.padding(14.dp)) {
                Caption("① 本机设备号")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        viewModel.deviceCode,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        color = Palette.Ink,
                    )
                    TextLink("复制", onClick = {
                        clipboard.setText(AnnotatedString(viewModel.deviceCode))
                    })
                }
                Caption(
                    "把这个设备号发给管理者，换取只能在本机使用的密钥。",
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        // ② 授权密钥：输入框放白卡片里、带描边，并配一个明显的「粘贴」按钮
        CardBox(Modifier.padding(top = 12.dp)) {
            Column(Modifier.padding(14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Caption("② 粘贴授权密钥")
                    TextLink("从剪贴板粘贴", onClick = {
                        clipboard.getText()?.text?.let {
                            input = it
                            viewModel.clearUnlockNotice()
                        }
                    })
                }
                LhTextField(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .border(1.5.dp, Palette.Line, RoundedCornerShape(9.dp)),
                    value = input,
                    onValueChange = {
                        input = it
                        viewModel.clearUnlockNotice()
                    },
                    placeholder = "点右上角「从剪贴板粘贴」，或在此输入密钥",
                    minHeight = 92.dp,
                    fontSize = 13.sp,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                )
                val notice = viewModel.unlockNotice
                if (notice != null) {
                    Caption(notice, modifier = Modifier.padding(top = 8.dp), color = Palette.Purple)
                }
            }
        }

        PrimaryButton(
            "进入",
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
        ) {
            viewModel.submitKey(input)
        }

        Caption(
            "每个密钥只绑定一台设备，仅限本机使用，请勿分享给他人（发给别人也用不了）。" +
                "换手机或恢复出厂设置后需重新获取；重装、升级无需更换。",
            modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
            color = Palette.Ink,
        )
    }
}
