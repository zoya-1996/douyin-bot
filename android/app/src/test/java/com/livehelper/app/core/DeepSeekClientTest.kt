package com.livehelper.app.core

import com.livehelper.app.data.RoomInfo
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** 对着本地假接口核对生成评论的请求：模型名、关闭思考模式、出错时的处理。 */
class DeepSeekClientTest {

    private val path = "/chat/completions"
    private val room = RoomInfo(host = "山屿咖啡", speech = "这款是中度烘焙")

    private fun answer(content: String) =
        200 to """{"choices":[{"message":{"role":"assistant","content":${JSONObject.quote(content)}}}]}"""

    @Test
    fun `asks the current model with thinking switched off`() = runBlocking {
        FakeApi(answer("「这个酸不酸啊」\n（解释）")).use { api ->
            val comment = DeepSeekClient(api.url(path)).generate("sk-test", "模板", room, listOf("上一条"))

            assertEquals("只取第一行并去掉引号", "这个酸不酸啊", comment)
            val request = api.requests.single()
            assertEquals("POST", request.method)
            assertEquals("Bearer sk-test", request.headers["authorization"])
            val sent = JSONObject(request.text)
            assertEquals("deepseek-flash", sent.getString("model"))
            assertEquals("disabled", sent.getJSONObject("thinking").getString("type"))
            assertEquals(60, sent.getInt("max_tokens"))
            assertFalse("这个参数接口已经不支持了", sent.has("frequency_penalty"))
            val message = sent.getJSONArray("messages").getJSONObject(0)
            assertEquals("user", message.getString("role"))
            assertTrue(message.getString("content").contains("主播刚才说的话（语音识别，可能有错字）：这款是中度烘焙"))
            assertFalse("主播名不交给 AI", message.getString("content").contains("山屿咖啡"))
        }
    }

    @Test
    fun `only ever asks for the flash model`() = runBlocking {
        assertEquals("deepseek-flash", DeepSeekClient.MODEL)
        FakeApi(answer("可以的"), answer("再来一条")).use { api ->
            val client = DeepSeekClient(api.url(path))
            client.generate("sk-test", "模板", room, emptyList())
            client.generate("sk-test", "模板", room, emptyList())
            assertEquals(listOf("deepseek-flash", "deepseek-flash"), api.requests.map { JSONObject(it.text).getString("model") })
        }
    }

    @Test
    fun `does not retry when the key is wrong and passes on the readable reason`() = runBlocking {
        val reply = """{"error":{"message":"Authentication Fails, Your api key is invalid","type":"authentication_error"}}"""
        FakeApi(401 to reply).use { api ->
            try {
                DeepSeekClient(api.url(path)).generate("bad", "模板", room, emptyList())
                fail("应该抛出异常")
            } catch (e: IOException) {
                assertEquals("API 错误 401 Authentication Fails, Your api key is invalid", e.message)
            }
            assertEquals(1, api.requests.size)
        }
    }

    @Test
    fun `an empty answer is an error rather than an empty comment`() = runBlocking {
        FakeApi(answer("")).use { api ->
            try {
                DeepSeekClient(api.url(path)).generate("sk-test", "模板", room, emptyList())
                fail("应该抛出异常")
            } catch (e: IOException) {
                assertEquals("API 返回内容为空", e.message)
            }
        }
    }
}
