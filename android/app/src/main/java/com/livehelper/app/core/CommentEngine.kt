package com.livehelper.app.core

import com.livehelper.app.data.AppGraph
import com.livehelper.app.data.CommentMode
import com.livehelper.app.data.PlanConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * 自动评论：按方案定时取一条评论（词库随机 / DeepSeek 生成），交给 [LiveDriver] 在直播间里发出去。
 * 方案在每一轮开始时重新读取，所以保存后的改动下一轮就生效。
 */
class CommentEngine(
    private val scope: CoroutineScope,
    private val graph: AppGraph,
    private val driver: LiveDriver,
    private val ai: DeepSeekClient = DeepSeekClient(),
) {
    private var job: Job? = null
    private val history = ArrayDeque<String>()
    private var lastComment = ""

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { loop() }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        graph.runtime.update { it.copy(generating = false) }
    }

    private suspend fun loop() {
        val problem = configProblem(graph.config.state.value)
        if (problem != null) {
            graph.events.system("自动评论未启动：$problem")
            graph.runtime.update { it.copy(commentEnabled = false) }
            return
        }
        delay(Humanizer.humanDelayMs(2000, 4000))
        while (true) {
            awaitLiveRoom()
            runCycle()
            delay(Humanizer.commentIntervalMs(graph.config.state.value.intervalSec))
        }
    }

    /** 发一条评论，失败时最多重试 [MAX_RETRIES] 次，之后等下一轮。 */
    private suspend fun runCycle() {
        var attempt = 0
        while (true) {
            val failure = attemptOnce() ?: return
            attempt++
            if (attempt > MAX_RETRIES) {
                graph.events.system("评论未发出：$failure，等待下一轮")
                return
            }
            graph.events.system("评论未发出：$failure（重试 $attempt/$MAX_RETRIES）")
            delay(RETRY_BASE_MS * attempt)
            awaitLiveRoom()
        }
    }

    /** 成功返回 null，失败返回原因。 */
    private suspend fun attemptOnce(): String? {
        val config = graph.config.state.value
        val text = when (config.mode) {
            CommentMode.WORDS -> pickFromWords(config.wordList()) ?: return "词库为空"
            CommentMode.AI -> {
                if (config.apiKey.isBlank()) return "未配置 API Key"
                graph.runtime.update { it.copy(generating = true) }
                try {
                    ai.generate(config.apiKey, config.prompt, driver.readRoomInfo(), history.toList())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return "AI 生成失败（${e.message ?: e.javaClass.simpleName}）"
                } finally {
                    graph.runtime.update { it.copy(generating = false) }
                }
            }
        }
        return when (val result = driver.sendComment(text)) {
            SendResult.Sent -> {
                onSent(text)
                null
            }
            is SendResult.Failed -> result.reason
        }
    }

    private fun onSent(text: String) {
        lastComment = text
        history.addLast(text)
        while (history.size > HISTORY_SIZE) history.removeFirst()
        graph.events.comment(text)
        graph.stats.addComment()
        graph.runtime.update { it.copy(sessionComments = it.sessionComments + 1) }
    }

    /** 随机抽一条，尽量不和上一条重复。 */
    private fun pickFromWords(words: List<String>): String? {
        if (words.isEmpty()) return null
        if (words.size == 1) return words[0]
        var pick = words[Random.nextInt(words.size)]
        var attempts = 0
        while (pick == lastComment && attempts < 5) {
            pick = words[Random.nextInt(words.size)]
            attempts++
        }
        return pick
    }

    private suspend fun awaitLiveRoom() {
        var waited = 0L
        var announced = false
        while (!driver.isLiveReady()) {
            if (!announced && waited >= ANNOUNCE_WAIT_MS) {
                graph.events.system("自动评论等待中：回到抖音直播间后继续")
                announced = true
            }
            delay(READY_POLL_MS)
            waited += READY_POLL_MS
        }
    }

    companion object {
        private const val MAX_RETRIES = 3
        private const val RETRY_BASE_MS = 3000L
        private const val HISTORY_SIZE = 15
        private const val READY_POLL_MS = 1500L
        private const val ANNOUNCE_WAIT_MS = 4500L

        /** 当前方案不能开始自动评论的原因；可以开始时返回 null。 */
        fun configProblem(config: PlanConfig): String? = when {
            config.mode == CommentMode.WORDS && config.wordList().isEmpty() -> "词库为空，请先在方案页填写评论"
            config.mode == CommentMode.AI && config.apiKey.isBlank() -> "尚未填写 DeepSeek API Key"
            config.mode == CommentMode.AI && config.prompt.isBlank() -> "尚未填写生成提示词"
            else -> null
        }
    }
}
