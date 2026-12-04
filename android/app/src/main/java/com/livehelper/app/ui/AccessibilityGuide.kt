package com.livehelper.app.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.livehelper.app.service.AccessibilitySetup
import com.livehelper.app.service.PhoneGuide
import com.livehelper.app.ui.components.PrimaryButton
import com.livehelper.app.ui.components.SecondaryButton
import com.livehelper.app.ui.components.TextLink
import com.livehelper.app.ui.theme.Palette

/**
 * 开启无障碍的引导：优先一键跳到本应用的开关，同时按手机品牌给出手动路径，
 * 以及 Android 13+ 开关变灰、服务被系统清理这两种常见情况的处理办法。
 */
@Composable
fun AccessibilityGuideDialog(
    viewModel: MainViewModel,
    enabledButIdle: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val guide = remember { PhoneGuide.current() }
    val direct = remember { AccessibilitySetup.canEnableDirectly(context) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Palette.Fog),
        ) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 4.dp)) {
                Text("开启无障碍服务", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (direct) {
                        "已获得系统授权，点「一键开启」即可，不用进设置。"
                    } else {
                        "点「去设置」会尽量直接打开本应用的开关，打开并确认后会自动回到这里。"
                    },
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = Palette.Muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            // 中间的说明可以滚动；按钮固定在底部，不用下滑就能点到
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
            ) {
                if (enabledButIdle) {
                    Tip(
                        title = "开关已经打开，但服务没在运行",
                        body = "通常是被系统清理了。进设置把「直播互动助手」的开关关掉，再重新打开一次。",
                        warm = true,
                    )
                }

                Text(
                    "${guide.name}：手动开启路径",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
                val steps = guide.steps + "点「直播互动助手」，打开开关并确认"
                steps.forEachIndexed { index, step -> Step(index + 1, step) }
                Text(
                    "各系统版本的叫法可能略有不同，找不到时在设置顶部搜索「无障碍」。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Palette.Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Tip(
                        title = "开关是灰色的、点不动？",
                        body = "这是 Android 13 起对手动安装应用的限制：打开「应用信息」→ 右上角 ⋮ →「允许受限制的设置」，再回来开启。",
                        action = "打开应用信息" to { viewModel.openAppDetails(context) },
                    )
                }

                Tip(
                    title = "防止服务被系统关掉",
                    body = "${guide.keepAlive}。设置项一般在「应用信息」里。",
                    action = "打开应用信息" to { viewModel.openAppDetails(context) },
                )

                if (!direct) {
                    Text(
                        "有电脑的话，可以连上手机执行下面的命令授权一次，以后在这里就能一键开启：",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = Palette.Muted,
                        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
                    )
                    SelectionContainer {
                        Text(
                            AccessibilitySetup.grantCommand(context),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .border(1.dp, Palette.Line, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                        )
                    }
                }

            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Palette.Line),
            )
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SecondaryButton("取消", Modifier.weight(1f), onDismiss)
                    if (direct) {
                        PrimaryButton("一键开启", Modifier.weight(1f)) {
                            onDismiss()
                            viewModel.enableServiceDirectly()
                        }
                    } else {
                        PrimaryButton("去设置", Modifier.weight(1f)) {
                            onDismiss()
                            viewModel.goToAccessibilitySettings(context)
                        }
                    }
                }
                if (direct) {
                    TextLink(
                        "仍然去系统设置",
                        onClick = {
                            onDismiss()
                            viewModel.goToAccessibilitySettings(context)
                        },
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(
        Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(Palette.Tint),
            contentAlignment = Alignment.Center,
        ) {
            Text(number.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Palette.Purple)
        }
        Text(text, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun Tip(
    title: String,
    body: String,
    warm: Boolean = false,
    action: Pair<String, () -> Unit>? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val fill = if (warm) Color(0xFFFCEDE5) else Color(0xFFEEEBF6)
    val edge = if (warm) Color(0xFFF2D6C6) else Color(0xFFE5DFF0)
    Column(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(1.dp, edge, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(
            body,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = Color(0xFF555160),
            modifier = Modifier.padding(top = 3.dp),
        )
        if (action != null) {
            TextLink(action.first, onClick = action.second, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
