package com.livehelper.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** 对着本地假接口核对：语音识别的请求是不是 DeepSeek 文档要求的样子，返回的文字有没有正确取出来。 */
class AsrClientTest {

    private val path = "/v1/tools/asr"

    @Test
    fun `uploads the audio as the only multipart field and returns the transcript`() = runBlocking {
        FakeApi(200 to """{"request_id":"r1","text":"这款咖啡\n酸度比较低","duration_ms":3000}""").use { api ->
            val pcm = ShortArray(16_000 * 3) { (it % 200 - 100).toShort() }

            val text = AsrClient(api.url(path)).transcribe("sk-test", pcm, 16_000)

            assertEquals("这款咖啡 酸度比较低", text)
            val request = api.requests.single()
            assertEquals("POST", request.method)
            assertEquals(path, request.path)
            assertEquals("Bearer sk-test", request.headers["authorization"])
            val contentType = request.headers.getValue("content-type")
            assertTrue(contentType, contentType.startsWith("multipart/form-data; boundary="))
            val boundary = contentType.substringAfter("boundary=")
            assertEquals(request.body.size.toString(), request.headers["content-length"])

            // 文档里只有 file 一个字段：请求体应该正好是「file 的头 + 整段 WAV + 结束分隔符」
            val head = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"live.wav\"\r\n" +
                "Content-Type: audio/wav\r\n\r\n"
            val expected = head.toByteArray() + AsrClient.wavBytes(pcm, 16_000) + "\r\n--$boundary--\r\n".toByteArray()
            assertTrue("请求体和预期不一致", request.body.contentEquals(expected))
            assertFalse(request.body.toString(Charsets.ISO_8859_1).contains("name=\"model\""))
        }
    }

    @Test
    fun `the default endpoint is the documented DeepSeek one`() {
        assertEquals("https://api.deepseek.com/v1/tools/asr", AsrClient.ENDPOINT)
    }

    @Test
    fun `reports the status and the readable reason when the key is rejected`() = runBlocking {
        val reply = """{"error":{"message":"Authentication Fails, Your api key is invalid","type":"authentication_error"}}"""
        FakeApi(401 to reply).use { api ->
            try {
                AsrClient(api.url(path)).transcribe("bad-key", ShortArray(16_000), 16_000)
                fail("应该抛出异常")
            } catch (e: IOException) {
                assertEquals("接口返回 401 Authentication Fails, Your api key is invalid", e.message)
            }
        }
    }

    @Test
    fun `an answer without text is treated as nothing heard`() = runBlocking {
        FakeApi(200 to """{"request_id":"r2","text":"","duration_ms":1000}""").use { api ->
            assertEquals("", AsrClient(api.url(path)).transcribe("sk-test", ShortArray(16_000), 16_000))
        }
    }
}
