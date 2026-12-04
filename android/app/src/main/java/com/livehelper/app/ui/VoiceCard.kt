package com.livehelper.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livehelper.app.core.LiveAudio
import com.livehelper.app.ui.components.Caption
import com.livehelper.app.ui.components.CardBox
import com.livehelper.app.ui.components.LhSwitch
import com.livehelper.app.ui.components.SectionLabel

/** 方案页 AI 模式下的「主播语音」：要不要把主播刚说的话转成文字交给 AI。 */
@Composable
fun VoiceCard(viewModel: MainViewModel) {
    val draft = viewModel.draft

    SectionLabel("主播语音")
    CardBox {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 9.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
            ) {
                Text("结合主播语音", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Caption("把主播刚说的话转成文字，一起交给 AI", Modifier.padding(top = 3.dp))
            }
            LhSwitch(
                checked = draft.audioContext,
                onCheckedChange = { viewModel.editDraft { copy(audioContext = it) } },
                label = "结合主播语音",
            )
        }

        if (draft.audioContext) {
            Caption(
                "不用另外配置，语音识别用的就是上面的 DeepSeek Key。开始时系统会弹出录屏授权：" +
                    "本应用只取抖音的声音、不录画面；声音只放在内存里、最多保留最近 ${LiveAudio.KEEP_SECONDS} 秒，" +
                    "生成评论时发给 DeepSeek 转成文字，关掉自动评论就立即清除，手机上不会留下任何录音或录屏文件。" +
                    "进直播间后一直录不到声音的话，会在记录页提醒。",
                Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            )
        }
    }
}
