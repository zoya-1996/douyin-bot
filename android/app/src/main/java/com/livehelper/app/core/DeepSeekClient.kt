package com.livehelper.app.core

import com.livehelper.app.data.RoomInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class DeepSeekClient(private val url: String = ENDPOINT) {

    suspend fun generate(
        apiKey: String,
        prompt: String,
        room: RoomInfo,
        history: List<String>,
    ): String = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("model", MODEL)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user").put("content", buildPrompt(prompt, room, history)),
                ),
            )
            // 一句弹幕不需要推理。思考模式默认是开的，不关掉的话 60 个 token 会先被推理用光，拿到的是空内容
            .put("thinking", JSONObject().put("type", "disabled"))
            .put("max_tokens", 60)
            .put("temperature", 1.0)
            .put("top_p", 0.95)

        val (code, body) = post(apiKey, payload)
        if (code !in 200..299) throw IOException("API 错误 $code ${apiErrorMessage(body)}".trim())
        val content = JSONObject(body)
            .optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()
        clean(content).ifEmpty { throw IOException("API 返回内容为空") }
    }

    private fun post(apiKey: String, payload: JSONObject): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            return code to stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val ENDPOINT = "https://api.deepseek.com/chat/completions"

        /** DeepSeek V4.1 Flash 在接口里的模型名。 */
        const val MODEL = "deepseek-flash"

        private const val MAX_LENGTH = 30
        private const val CHAT_LINES = 8
        private val LEADING_QUOTES = Regex("^[\"'「『【\\[《“‘]+")
        private val TRAILING_QUOTES = Regex("[\"'」』】\\]》”’]+$")
        private val MENTION = Regex("[@＠][^\\s@＠]+\\s*")

        /** 「主播，××」「××，主播」这种单纯喊人的开头 / 结尾。只认带标点或空格隔开的，免得把「主播的声音…」削坏。 */
        private val HOST_CALL_HEAD = Regex("^(?:主播)+[，,、：:！!～~\\s]+")
        private val HOST_CALL_TAIL = Regex("[，,、\\s]+主播[！!。.～~]*$")

        /**
         * 不管用的是哪个提示词，都固定附上这一条：直播间里大家打字是直接说事的，不点名，也不会句句带「主播」。
         * 主播名和观众昵称本来就不交给 AI（见 [buildPrompt]），名字那半句管的是主播嘴里念出来、被语音识别带进来的。
         * 例子故意用「××」而不是具体的话，免得被照抄进弹幕。
         */
        const val NO_ADDRESSING =
            "不要称呼人：直播间里大家打字都是直接说事，不带称呼。弹幕里不要出现任何人的名字或昵称（主播的、观众的都不要），" +
                "不要 @ 人，不要指名回复某个观众，也不用带「主播」这两个字：想说「主播，××」的时候，直接说「××」就行。" +
                "上面的内容里就算带着名字，也别写进弹幕。"

        /**
         * 提示词后面附上直播间里的实际内容。主播名不附，弹幕只留说的话、去掉昵称（[ChatLines]），
         * 所以 AI 手里没有可以拿来点名的名字。
         */
        fun buildPrompt(prompt: String, room: RoomInfo, history: List<String>): String {
            val chat = ChatLines.withoutNames(room.recentChat).takeLast(CHAT_LINES)
            val context = buildList {
                if (room.product.isNotEmpty()) add("正在讲解的商品：${room.product}")
                if (room.speech.isNotEmpty()) add("主播刚才说的话（语音识别，可能有错字）：${room.speech}")
                if (chat.isNotEmpty()) add("最近弹幕：${chat.joinToString(" | ")}")
            }.joinToString("\n").ifEmpty { "（暂未获取到）" }

            val avoid = if (history.isEmpty()) "" else {
                val listed = history.mapIndexed { index, item -> "${index + 1}. $item" }.joinToString("\n")
                "\n\n注意：以下是最近已发送过的评论，必须生成与它们内容和表达方式完全不同的新评论：\n$listed"
            }
            return "$prompt\n\n直播间信息：\n$context\n\n$NO_ADDRESSING$avoid"
        }

        /** 只取第一行，去掉首尾引号 / 括号、@ 某人和单纯喊「主播」的开头结尾，限制长度。 */
        fun clean(raw: String): String =
            raw.trim().lineSequence().firstOrNull().orEmpty().trim()
                .replace(LEADING_QUOTES, "")
                .replace(TRAILING_QUOTES, "")
                .replace(MENTION, "")
                .trim()
                .replace(HOST_CALL_HEAD, "")
                .replace(HOST_CALL_TAIL, "")
                .trim()
                .take(MAX_LENGTH)
    }
}
