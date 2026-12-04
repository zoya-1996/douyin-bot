package com.livehelper.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livehelper.app.ui.components.ClockIcon
import com.livehelper.app.ui.components.DeskIcon
import com.livehelper.app.ui.components.PlanIcon
import com.livehelper.app.ui.theme.Palette

enum class Tab(val label: String) {
    DESK("工作台"),
    PLAN("方案"),
    LOG("记录"),
}

@Composable
fun MainScreen(viewModel: MainViewModel) {
    if (!viewModel.unlocked) {
        UnlockScreen(viewModel)
        return
    }

    var tab by rememberSaveable { mutableStateOf(Tab.DESK) }
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    BackHandler(enabled = tab != Tab.DESK) { tab = Tab.DESK }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Fog)
            .statusBarsPadding()
            .imePadding(),
    ) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (tab) {
                Tab.DESK -> DeskScreen(viewModel, onOpenTab = { tab = it })
                Tab.PLAN -> PlanScreen(viewModel, onOpenTab = { tab = it })
                Tab.LOG -> LogScreen(viewModel)
            }
        }
        // 键盘弹出时让出底部导航的位置，给输入框更多空间
        if (!keyboardOpen) BottomNav(tab, onSelect = { tab = it })
    }
}

@Composable
private fun BottomNav(current: Tab, onSelect: (Tab) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.NavSurface),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Palette.Line),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 5.dp, end = 5.dp, top = 8.dp, bottom = 3.dp),
        ) {
            for (tab in Tab.entries) {
                NavItem(tab, selected = tab == current, modifier = Modifier.weight(1f)) { onSelect(tab) }
            }
        }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) Color(0xFF493287) else Color(0xFF686577)
    Column(
        modifier
            .heightIn(min = 47.dp)
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(width = 52.dp, height = 25.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (selected) Color(0xFFE2D9F6) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            when (tab) {
                Tab.DESK -> DeskIcon(color)
                Tab.PLAN -> PlanIcon(color)
                Tab.LOG -> ClockIcon(color)
            }
        }
        Text(
            tab.label,
            fontSize = 11.sp,
            color = color,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}
