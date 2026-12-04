package com.livehelper.app.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * 语音转文字，用的是 DeepSeek 自己的识别接口（/v1/tools/asr），和生成评论共用同一个 API Key。
 * 音频在内存里打包成 16 位 PCM 的 WAV 直接上传，不经过文件。接口限制单次 120 秒、8MB，这里只传 20 秒。
 */
class AsrClient(private val url: String = ENDPOINT) {

    suspend fun transcribe(apiKey: String, pcm: ShortArray, sampleRate: Int): String = withContext(Dispatchers.IO) {
        val boundary = "----LiveHelper${System.nanoTime().toString(36)}"
        val head = buildString {
            append("--$boundary\r\n")
            append("Content-Disposition: form-data; name=\"file\"; filename=\"live.wav\"\r\n")
            append("Content-Type: audio/wav\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        val wav = wavBytes(pcm, sampleRate)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)

        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            // 不用流式上传：那样在 Key 无效（401）时读不到服务器返回的具体原因。20 秒的音频不到 1MB，整段缓冲没有负担
            connection.outputStream.use { out ->
                out.write(head)
                out.write(wav)
                out.write(tail)
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("接口返回 $code ${apiErrorMessage(body)}".trim())
            clean(JSONObject(body).optString("text"))
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val ENDPOINT = "https://api.deepseek.com/v1/tools/asr"
        private const val MAX_LENGTH = 200

        /** 去掉可能混在文字里的 <|zh|> 这类标记，压掉多余空白；太长时只留最近说的那一段。 */
        private val TAGS = Regex("<\\|[^|>]*\\|>")

        fun clean(raw: String): String =
            raw.replace(TAGS, "").replace(Regex("\\s+"), " ").trim().takeLast(MAX_LENGTH)

        /** 整段都很安静（峰值低于约 -50 dB）就不值得送去识别。 */
        fun isSilent(pcm: ShortArray): Boolean = pcm.none { abs(it.toInt()) > LiveAudio.QUIET_PEAK }

        fun wavBytes(pcm: ShortArray, sampleRate: Int): ByteArray {
            val dataSize = pcm.size * 2
            val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
            buffer.putInt(36 + dataSize)
            buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
            buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
            buffer.putInt(16)
            buffer.putShort(1) // PCM
            buffer.putShort(1) // 单声道
            buffer.putInt(sampleRate)
            buffer.putInt(sampleRate * 2)
            buffer.putShort(2)
            buffer.putShort(16)
            buffer.put("data".toByteArray(Charsets.US_ASCII))
            buffer.putInt(dataSize)
            for (sample in pcm) buffer.putShort(sample)
            return buffer.array()
        }
    }
}

/** 从 DeepSeek 的错误响应里取出人能看懂的那句话，取不到就原样截一段。 */
internal fun apiErrorMessage(body: String): String {
    val parsed = runCatching { JSONObject(body) }.getOrNull()
    val message = parsed?.optJSONObject("error")?.optString("message").orEmpty()
        .ifEmpty { parsed?.optString("message").orEmpty() }
    return message.ifEmpty { body }.take(120)
}

/** 把「主播刚才说的话」取出来给评论引擎用。识别失败不影响发评论，只是这一条不参考语音。 */
class SpeechContext(
    private val audio: LiveAudio,
    private val onProblem: (String) -> Unit,
    private val asr: AsrClient = AsrClient(),
) {
    private var lastProblemAt = 0L

    suspend fun recent(apiKey: String): String {
        if (apiKey.isBlank()) return ""
        val pcm = audio.recent(LiveAudio.RECENT_SECONDS) ?: return ""
        if (AsrClient.isSilent(pcm)) return ""
        return try {
            asr.transcribe(apiKey, pcm, LiveAudio.SAMPLE_RATE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val now = System.currentTimeMillis()
            if (now - lastProblemAt > PROBLEM_INTERVAL_MS) {
                lastProblemAt = now
                onProblem("语音识别失败（${e.message ?: e.javaClass.simpleName}），这条评论没有参考主播语音")
            }
            ""
        }
    }

    private companion object {
        const val PROBLEM_INTERVAL_MS = 5 * 60_000L
    }
}
