package com.livehelper.app.core

import com.livehelper.app.data.RoomInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class DeepSeekClient {

    suspend fun generate(
        apiKey: String,
        prompt: String,
        room: RoomInfo,
        history: List<String>,
    ): String = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("model", "deepseek-chat")
            .put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user").put("content", buildPrompt(prompt, room, history)),
                ),
            )
            .put("max_tokens", 60)
            .put("temperature", 1.0)
            .put("top_p", 0.95)
            .put("frequency_penalty", 1.5)

        val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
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
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("API 错误 $code ${body.take(120)}".trim())

            val content = JSONObject(body)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            clean(content).ifEmpty { throw IOException("API 返回内容为空") }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val ENDPOINT = "https://api.deepseek.com/chat/completions"
        private const val MAX_LENGTH = 30
        private val LEADING_QUOTES = Regex("^[\"'「『【\\[《“‘]+")
        private val TRAILING_QUOTES = Regex("[\"'」』】\\]》”’]+$")

        fun buildPrompt(prompt: String, room: RoomInfo, history: List<String>): String {
            val context = buildList {
                if (room.host.isNotEmpty()) add("主播名：${room.host}")
                if (room.recentChat.isNotEmpty()) add("最近弹幕：${room.recentChat.take(8).joinToString(" | ")}")
            }.joinToString("\n").ifEmpty { "（暂未获取到）" }

            val avoid = if (history.isEmpty()) "" else {
                val listed = history.mapIndexed { index, item -> "${index + 1}. $item" }.joinToString("\n")
                "\n\n注意：以下是最近已发送过的评论，必须生成与它们内容和表达方式完全不同的新评论：\n$listed"
            }
            return "$prompt\n\n直播间信息：\n$context$avoid"
        }

        /** 只取第一行，去掉首尾引号 / 括号，限制长度。 */
        fun clean(raw: String): String =
            raw.trim().lineSequence().firstOrNull().orEmpty().trim()
                .replace(LEADING_QUOTES, "")
                .replace(TRAILING_QUOTES, "")
                .trim()
                .take(MAX_LENGTH)
    }
}
