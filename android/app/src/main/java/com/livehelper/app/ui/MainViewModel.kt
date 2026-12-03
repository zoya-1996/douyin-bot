package com.livehelper.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.livehelper.app.core.CommentEngine
import com.livehelper.app.core.DouyinLauncher
import com.livehelper.app.data.AppGraph
import com.livehelper.app.data.CommentMode
import com.livehelper.app.data.EventKind
import com.livehelper.app.data.LogEvent
import com.livehelper.app.data.PlanConfig
import com.livehelper.app.data.RuntimeState
import com.livehelper.app.data.Totals
import kotlinx.coroutines.flow.StateFlow

/** 方案页上正在编辑、尚未保存的内容。数字先按文本存，保存时再校验。 */
data class PlanDraft(
    val mode: CommentMode,
    val interval: String,
    val words: String,
    val prompt: String,
    val apiKey: String,
    val likeMin: String,
    val likeMax: String,
) {
    companion object {
        fun from(config: PlanConfig) = PlanDraft(
            mode = config.mode,
            interval = config.intervalSec.toString(),
            words = config.words,
            prompt = config.prompt,
            apiKey = config.apiKey,
            likeMin = config.likeMin.toString(),
            likeMax = config.likeMax.toString(),
        )
    }
}

data class Notice(val text: String, val isError: Boolean = false)

enum class LogFilter(val label: String, val kind: EventKind?) {
    ALL("全部", null),
    COMMENT("评论", EventKind.COMMENT),
    LIKE("点赞", EventKind.LIKE),
    SYSTEM("系统", EventKind.SYSTEM),
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = AppGraph.get(application)

    val config: StateFlow<PlanConfig> = graph.config.state
    val runtime: StateFlow<RuntimeState> = graph.runtime.state
    val events: StateFlow<List<LogEvent>> = graph.events.state
    val totals: StateFlow<Totals> = graph.stats.state

    var draft by mutableStateOf(PlanDraft.from(config.value))
        private set
    var planNotice by mutableStateOf<Notice?>(null)
        private set
    var deskNotice by mutableStateOf<Notice?>(null)
        private set
    var logFilter by mutableStateOf(LogFilter.ALL)

    // ------------------------------------------------------------ 工作台

    fun setCommentEnabled(enabled: Boolean) {
        if (enabled) {
            val state = runtime.value
            if (!state.serviceConnected) {
                deskNotice = Notice("请先开启无障碍服务，再打开自动评论。", isError = true)
                return
            }
            val problem = CommentEngine.configProblem(config.value)
            if (problem != null) {
                deskNotice = Notice("$problem。", isError = true)
                return
            }
            deskNotice = if (state.liveInFront) null else Notice("已开启，进入抖音直播间后自动开始。")
        } else {
            deskNotice = null
        }
        graph.runtime.update { it.copy(commentEnabled = enabled) }
        graph.events.system("自动评论" + if (enabled) "已开启" else "已暂停")
    }

    fun setLikeEnabled(enabled: Boolean) {
        if (enabled) {
            val state = runtime.value
            if (!state.serviceConnected) {
                deskNotice = Notice("请先开启无障碍服务，再打开自动点赞。", isError = true)
                return
            }
            deskNotice = if (state.liveInFront) null else Notice("已开启，进入抖音直播间后自动开始。")
        } else {
            deskNotice = null
        }
        graph.runtime.update { it.copy(likeEnabled = enabled) }
        graph.events.system("自动点赞" + if (enabled) "已开启" else "已暂停")
    }

    /** 打开抖音；[roomInput] 非空时尝试直接跳到对应直播间，并记住这次填的内容。 */
    fun openDouyin(roomInput: String) {
        val trimmed = roomInput.trim()
        if (trimmed != config.value.roomLink) graph.config.save(config.value.copy(roomLink = trimmed))
        val opened = DouyinLauncher.open(getApplication<Application>(), trimmed)
        deskNotice = if (opened) null else Notice("没有找到抖音，请先安装抖音 App。", isError = true)
    }

    fun returnToDouyin() {
        val opened = DouyinLauncher.open(getApplication<Application>())
        deskNotice = if (opened) null else Notice("没有找到抖音，请先安装抖音 App。", isError = true)
    }

    // ------------------------------------------------------------ 方案

    fun editDraft(change: PlanDraft.() -> PlanDraft) {
        draft = draft.change()
        planNotice = null
    }

    fun stepInterval(direction: Int) {
        val base = draft.interval.toIntOrNull() ?: config.value.intervalSec
        val next = (base + PlanConfig.INTERVAL_STEP * direction)
            .coerceIn(PlanConfig.MIN_INTERVAL, PlanConfig.MAX_INTERVAL)
        editDraft { copy(interval = next.toString()) }
    }

    fun savePlan() {
        val current = draft
        val seconds = current.interval.toIntOrNull()
        if (seconds == null || seconds !in PlanConfig.MIN_INTERVAL..PlanConfig.MAX_INTERVAL) {
            planNotice = Notice(
                "请检查发送间隔，填写 ${PlanConfig.MIN_INTERVAL}–${PlanConfig.MAX_INTERVAL} 之间的整数秒数。",
                isError = true,
            )
            return
        }
        if (current.mode == CommentMode.WORDS && current.words.isBlank()) {
            planNotice = Notice("请先填写至少一条评论。", isError = true)
            return
        }
        if (current.mode == CommentMode.AI && current.apiKey.isBlank()) {
            planNotice = Notice("请填写 DeepSeek API Key。", isError = true)
            return
        }
        if (current.mode == CommentMode.AI && current.prompt.isBlank()) {
            planNotice = Notice("请填写评论的生成要求。", isError = true)
            return
        }
        val rates = PlanConfig.MIN_LIKE_RATE..PlanConfig.MAX_LIKE_RATE
        val likeA = current.likeMin.toIntOrNull()
        val likeB = current.likeMax.toIntOrNull()
        if (likeA == null || likeB == null || likeA !in rates || likeB !in rates) {
            planNotice = Notice(
                "请检查点赞频率，填写 ${PlanConfig.MIN_LIKE_RATE}–${PlanConfig.MAX_LIKE_RATE} 之间的整数。",
                isError = true,
            )
            return
        }

        val saved = config.value.copy(
            mode = current.mode,
            intervalSec = seconds,
            words = current.words.trim(),
            prompt = current.prompt.trim(),
            apiKey = current.apiKey.trim(),
            likeMin = minOf(likeA, likeB),
            likeMax = maxOf(likeA, likeB),
        )
        graph.config.save(saved)
        draft = PlanDraft.from(saved)
        graph.events.system("已保存${saved.mode.label}方案，间隔 $seconds 秒")
        planNotice = Notice("方案已保存")
    }

    // ------------------------------------------------------------ 记录

    fun clearLog() = graph.events.clear()
}
