package com.livehelper.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import com.livehelper.app.ui.components.SecondaryButton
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

        // 本机设备号：用户发给管理者，换取绑定这台手机的密钥
        CardBox {
            Column(Modifier.padding(14.dp)) {
                Caption("本机设备号")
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

        LhTextField(
            modifier = Modifier.padding(top = 16.dp),
            value = input,
            onValueChange = {
                input = it
                viewModel.clearUnlockNotice()
            },
            placeholder = "把授权密钥粘贴到这里",
            minHeight = 86.dp,
            fontSize = 13.sp,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )

        val notice = viewModel.unlockNotice
        if (notice != null) {
            Caption(notice, modifier = Modifier.padding(top = 10.dp, start = 2.dp), color = Palette.Purple)
        }

        SecondaryButton(
            "粘贴",
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
        ) {
            clipboard.getText()?.text?.let {
                input = it
                viewModel.clearUnlockNotice()
            }
        }

        PrimaryButton(
            "进入",
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
        ) {
            viewModel.submitKey(input)
        }

        Caption(
            "密钥请自行妥善保管。换手机或重装后需要重新输入，没有密钥请联系提供方。",
            modifier = Modifier.padding(top = 20.dp, bottom = 24.dp),
        )
    }
}
