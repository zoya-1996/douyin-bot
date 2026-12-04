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
    private val speech = SpeechContext(graph.audio, onProblem = { graph.events.system(it) })
    private val gate = RoomGate(
        isReady = driver::isLiveReady,
        // 等得久了才说：刚点完「开始」、人还在去直播间的路上，那几秒不用提示
        announceAfterMs = WAIT_NOTICE_MS,
        onLongWait = {
            val reason = driver.notReadyReason() ?: "直播间到前台后继续"
            graph.alert("自动评论等待中：$reason", brief = "评论在等直播间（$reason）")
        },
    )
    private var job: Job? = null
    private val history = ArrayDeque<String>()
    private var lastComment = ""
    private var lastProduct = ""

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
            try {
                gate.await()
                runCycle()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读界面、点按钮都要跨进程，偶尔会抛异常；不能让它把自动评论（甚至整个应用）带停
                graph.events.system("评论出了点问题（${e.message ?: e.javaClass.simpleName}），等待下一轮")
            }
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
                graph.alert("评论未发出：$failure，等待下一轮", brief = "评论没发出去（$failure）")
                return
            }
            graph.events.system("评论未发出：$failure（重试 $attempt/$MAX_RETRIES）")
            delay(RETRY_BASE_MS * attempt)
            gate.await()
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
                    val heard = if (config.wantsSpeech) speech.recent(config.apiKey) else ""
                    val room = driver.readRoomInfo().copy(speech = heard)
                    noteProduct(room.product)
                    val comment = ai.generate(config.apiKey, config.prompt, room, history.toList())
                    if (heard.isNotEmpty()) graph.events.system("参考了主播语音：「${heard.takeLast(30)}」")
                    comment
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return "AI 生成失败（${e.message ?: e.javaClass.simpleName}）"
                } finally {
                    graph.runtime.update { it.copy(generating = false) }
                }
            }
        }
        // 生成要花几秒（语音识别 + AI），这期间人可能已经离开直播间：发之前再确认一次，
        // 不然这条会被发到当时正开着的别的页面上
        if (!driver.isLiveReady()) return "直播间不在前台"
        return when (val result = driver.sendComment(text)) {
            SendResult.Sent -> {
                onSent(text)
                null
            }
            is SendResult.Failed -> result.reason
        }
    }

    /** 讲解的商品换了就记一笔，方便在记录页确认卡片读得对不对。 */
    private fun noteProduct(product: String) {
        if (product.isEmpty() || product == lastProduct) return
        lastProduct = product
        graph.events.system("识别到讲解商品：$product")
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

    companion object {
        private const val MAX_RETRIES = 3
        private const val RETRY_BASE_MS = 3000L
        private const val HISTORY_SIZE = 15
        private const val WAIT_NOTICE_MS = 15_000L

        /** 当前方案不能开始自动评论的原因；可以开始时返回 null。 */
        fun configProblem(config: PlanConfig): String? = when {
            config.mode == CommentMode.WORDS && config.wordList().isEmpty() -> "词库为空，请先在方案页填写评论"
            config.mode == CommentMode.AI && config.apiKey.isBlank() -> "尚未填写 DeepSeek API Key"
            config.mode == CommentMode.AI && config.prompt.isBlank() -> "尚未填写生成提示词"
            else -> null
        }
    }
}
