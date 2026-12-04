package com.livehelper.app.core

import com.livehelper.app.data.RoomInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class SpeechPipelineTest {

    private val rate = LiveAudio.SAMPLE_RATE

    /** 每个采样的值就是它的序号（对 Short 取模），方便核对顺序。 */
    private fun LiveAudio.appendRamp(from: Int, count: Int) {
        val chunk = ShortArray(count) { (from + it).toShort() }
        append(chunk, count)
    }

    @Test
    fun `audio is only available while listening and once enough has been heard`() {
        val audio = LiveAudio()
        audio.appendRamp(0, rate * 5)
        assertNull("没在收听时不应该给出声音", audio.recent(20))

        audio.start()
        audio.appendRamp(0, rate * 2)
        assertNull("不足 3 秒时不值得识别", audio.recent(20))

        audio.appendRamp(rate * 2, rate * 3)
        val heard = audio.recent(20)
        assertNotNull(heard)
        assertEquals(rate * 5, heard!!.size)
        assertEquals(0.toShort(), heard.first())
        assertEquals((rate * 5 - 1).toShort(), heard.last())
    }

    @Test
    fun `ring keeps only the newest audio in order`() {
        val audio = LiveAudio()
        audio.start()
        val total = rate * 47 // 超过 30 秒的容量，中间会绕回
        var written = 0
        while (written < total) {
            val count = minOf(1600, total - written)
            audio.appendRamp(written, count)
            written += count
        }
        val heard = audio.recent(20)!!
        assertEquals(rate * 20, heard.size)
        val firstIndex = total - rate * 20
        for (offset in heard.indices step 997) {
            assertEquals((firstIndex + offset).toShort(), heard[offset])
        }
        assertEquals((total - 1).toShort(), heard.last())

        // 要的比存的多时，只给存下来的 30 秒
        assertEquals(rate * LiveAudio.KEEP_SECONDS, audio.recent(120)!!.size)
    }

    @Test
    fun `stopping wipes what was heard`() {
        val audio = LiveAudio()
        audio.start()
        audio.appendRamp(1, rate * 10)
        audio.stop()
        assertFalse(audio.listening.value)
        assertNull(audio.recent(20))

        audio.start()
        assertNull("重新开始后不应该还留着上一次的声音", audio.recent(20))
        audio.append(ShortArray(rate * 4), rate * 4)
        assertTrue(audio.recent(20)!!.all { it == 0.toShort() })
    }

    @Test
    fun `wav bytes carry a valid 16k mono pcm header`() {
        val pcm = shortArrayOf(1, -2, 0x1234, Short.MIN_VALUE)
        val wav = AsrClient.wavBytes(pcm, rate)
        val view = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals(44 + pcm.size * 2, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals(36 + pcm.size * 2, view.getInt(4))
        assertEquals("WAVEfmt ", String(wav, 8, 8, Charsets.US_ASCII))
        assertEquals(16, view.getInt(16))
        assertEquals(1, view.getShort(20).toInt()) // PCM
        assertEquals(1, view.getShort(22).toInt()) // 单声道
        assertEquals(rate, view.getInt(24))
        assertEquals(rate * 2, view.getInt(28))
        assertEquals(2, view.getShort(32).toInt())
        assertEquals(16, view.getShort(34).toInt())
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        assertEquals(pcm.size * 2, view.getInt(40))
        pcm.forEachIndexed { index, sample -> assertEquals(sample, view.getShort(44 + index * 2)) }
    }

    @Test
    fun `transcript is cleaned of model tags and kept short`() {
        assertEquals(
            "大家好 欢迎来到直播间",
            AsrClient.clean("<|zh|><|NEUTRAL|><|Speech|><|woitn|>大家好\n欢迎来到直播间  "),
        )
        assertEquals("", AsrClient.clean("<|nospeech|><|EMO_UNKNOWN|>"))
        val long = "啊".repeat(500) + "结尾"
        val cleaned = AsrClient.clean(long)
        assertEquals(200, cleaned.length)
        assertTrue("应该保留最新说的那一段", cleaned.endsWith("结尾"))
    }

    @Test
    fun `silence is detected so it is not uploaded`() {
        assertTrue(AsrClient.isSilent(ShortArray(rate)))
        assertTrue(AsrClient.isSilent(ShortArray(rate) { if (it % 2 == 0) 40 else -40 }))
        assertFalse(AsrClient.isSilent(ShortArray(rate).also { it[1234] = 3000 }))
    }

    @Test
    fun `prompt carries speech and product when present`() {
        val room = RoomInfo(
            host = "山屿咖啡",
            recentChat = listOf("多少钱", "有链接吗"),
            product = "挂耳咖啡 10 包（¥39.9）",
            speech = "这款是中度烘焙 酸度比较低",
        )
        val prompt = DeepSeekClient.buildPrompt("模板", room, listOf("上一条"))
        val lines = prompt.lines()
        val product = lines.indexOfFirst { it.startsWith("正在讲解的商品：挂耳咖啡") }
        val speech = lines.indexOfFirst { it.startsWith("主播刚才说的话") && it.endsWith("酸度比较低") }
        val chat = lines.indexOfFirst { it == "最近弹幕：多少钱 | 有链接吗" }
        val noAddressing = lines.indexOf(DeepSeekClient.NO_ADDRESSING)
        val avoid = lines.indexOf("1. 上一条")
        assertTrue(prompt.startsWith("模板\n\n直播间信息：\n"))
        assertTrue(
            "各项都应该出现，顺序为 商品 → 语音 → 弹幕 → 不称呼人 → 已发过的",
            product in 0 until speech && speech < chat && chat < noAddressing && noAddressing < avoid,
        )

        val bare = DeepSeekClient.buildPrompt("模板", RoomInfo(host = "山屿咖啡"), emptyList())
        assertFalse(bare.contains("主播刚才说的话"))
        assertFalse(bare.contains("正在讲解的商品"))
        assertTrue(
            "什么都没读到时也要带着不称呼人的要求",
            bare.endsWith("（暂未获取到）\n\n" + DeepSeekClient.NO_ADDRESSING),
        )
    }

    @Test
    fun `the fixed rule asks for plain talk without names or the word host`() {
        val rule = DeepSeekClient.NO_ADDRESSING
        assertTrue(rule.contains("不要出现任何人的名字或昵称"))
        assertTrue(rule.contains("不要 @ 人"))
        assertTrue(rule.contains("也不用带「主播」这两个字"))
        assertFalse("不能再教它「说到主播就叫主播」", rule.contains("叫「主播」"))
        assertFalse("例子用 ×× 占位，不给能照抄的整句", Regex("「[^「」×]{3,}」").containsMatchIn(rule))
    }

    @Test
    fun `no names reach the model`() {
        val room = RoomInfo(
            host = "山屿咖啡",
            recentChat = listOf(
                "欢迎来到直播间！抖音严禁未成年人直播或打赏",
                "早起的鸟 来了",
                "早起的鸟：这个酸不酸",
                "阿月: 多少钱一包",
                "老陈 为主播点赞了",
                "小北 送出了 小心心 x1",
                "小北：@早起的鸟 我买过不酸",
                "路人甲：@阿月",
                "有链接吗",
            ),
        )
        val prompt = DeepSeekClient.buildPrompt("模板", room, emptyList())
        assertTrue(prompt, prompt.contains("最近弹幕：这个酸不酸 | 多少钱一包 | 我买过不酸 | 有链接吗\n"))
        for (name in listOf("山屿咖啡", "早起的鸟", "阿月", "老陈", "小北", "路人甲", "主播名")) {
            assertFalse(name, prompt.contains(name))
        }
        assertTrue(prompt.contains(DeepSeekClient.NO_ADDRESSING))
    }

    @Test
    fun `chat lines keep what was said and the newest win`() {
        assertEquals("来了来了", ChatLines.content("阿月：来了来了"))
        assertEquals("带昵称的行里说什么都算弹幕", "欢迎新朋友", ChatLines.content("阿月：欢迎新朋友"))
        assertNull(ChatLines.content("阿月 关注了主播"))
        assertNull(ChatLines.content("阿月 加入了粉丝团"))
        assertNull(ChatLines.content("阿月："))
        assertEquals(listOf("666"), ChatLines.withoutNames(listOf("阿月：666", "老陈：666")))

        val many = (1..12).map { "观众$it：第${it}句" }
        val prompt = DeepSeekClient.buildPrompt("模板", RoomInfo(recentChat = many), emptyList())
        assertTrue(prompt, prompt.contains("最近弹幕：第5句 | "))
        assertTrue(prompt, prompt.contains(" | 第12句\n"))
        assertFalse("只留最新的 8 条", prompt.contains("第4句"))
    }

    @Test
    fun `a generated comment never keeps an at-mention`() {
        assertEquals("说得对", DeepSeekClient.clean("「@早起的鸟 说得对」"))
        assertEquals("这个价可以啊", DeepSeekClient.clean("这个价可以啊 @阿月"))
        assertEquals("", DeepSeekClient.clean("@阿月"))
    }

    @Test
    fun `a bare call-out to the host is dropped from a generated comment`() {
        assertEquals("这个多少钱", DeepSeekClient.clean("主播，这个多少钱"))
        assertEquals("这个多少钱", DeepSeekClient.clean("「主播 这个多少钱」"))
        assertEquals("唱得真好", DeepSeekClient.clean("主播主播！唱得真好"))
        assertEquals("这波可以啊", DeepSeekClient.clean("这波可以啊，主播"))
        assertEquals("再来一首", DeepSeekClient.clean("再来一首 主播！"))
        // 没有标点隔开的不动：那里的「主播」是句子的一部分，硬删会把话削坏
        assertEquals("主播的声音好好听", DeepSeekClient.clean("主播的声音好好听"))
        assertEquals("谢谢主播", DeepSeekClient.clean("谢谢主播"))
        assertEquals("这波可以", DeepSeekClient.clean("这波可以"))
    }

    @Test
    fun `templates are distinct, conversational and recognised only when unedited`() {
        val all = PromptTemplates.all
        assertEquals(listOf("通用", "游戏", "娱乐", "带货", "卖房"), all.map { it.label })
        assertEquals(all.size, all.map { it.prompt }.toSet().size)
        for (template in all) {
            assertTrue(template.label, template.prompt.contains("15个字以内"))
            assertTrue(template.label, template.prompt.contains("主播刚才说的话"))
            assertTrue(template.label, template.prompt.contains("那样打字"))
            assertTrue(template.label, template.prompt.contains("句尾不用加句号"))
            assertFalse("模板用聊天的口气写，不列条款", template.prompt.contains("要求：") || template.prompt.contains("\n1."))
            assertFalse("不称呼人由 buildPrompt 统一附上，模板里不重复", template.prompt.contains("昵称"))
            assertFalse(
                "模板里举的例子都是直接说事的，不带「主播」",
                Regex("「主播(?!刚才说的话」)").containsMatchIn(template.prompt),
            )
            assertFalse("模板不应该带着代码缩进", template.prompt.lines().any { it.startsWith(" ") })
            assertEquals(template, PromptTemplates.matching(template.prompt + "\n"))
            assertNull(PromptTemplates.matching(template.prompt + "再加一句"))
        }
        assertTrue(PromptTemplates.SALES.prompt.contains("就别说自己买过用过"))
        assertTrue(PromptTemplates.HOUSING.prompt.contains("别留电话、微信这些联系方式"))
    }

    @Test
    fun `long silence in the room is flagged and clears as soon as sound comes back`() {
        val audio = LiveAudio()
        audio.start()
        val nothing = ShortArray(rate) // 系统不让内录时，录到的就是全 0
        val faint = ShortArray(rate) { if (it % 2 == 0) 40 else -40 }
        val voice = ShortArray(rate) { (8000 * sin(2 * PI * 440 * it / rate)).toInt().toShort() }

        repeat(LiveAudio.RECENT_SECONDS - 1) { audio.append(nothing, rate) }
        assertFalse("还差 1 秒", audio.silent.value)
        audio.append(faint, rate)
        assertTrue("很弱的底噪也算没声音", audio.silent.value)
        assertTrue("这时送去识别的那一段也是静音", AsrClient.isSilent(audio.recent(LiveAudio.RECENT_SECONDS)!!))

        audio.append(voice, rate)
        assertFalse("一录到声音就恢复", audio.silent.value)
        repeat(LiveAudio.RECENT_SECONDS - 1) { audio.append(nothing, rate) }
        assertFalse("恢复后要重新数满才算", audio.silent.value)
        audio.append(nothing, rate)
        assertTrue(audio.silent.value)

        audio.stop()
        assertFalse("停止收听后不再算「没录到声音」", audio.silent.value)
    }

    @Test
    fun `silence only counts while the live room is in front`() {
        val audio = LiveAudio()
        audio.start()
        val nothing = ShortArray(rate)

        repeat(60) { audio.append(nothing, rate, inRoom = false) }
        assertFalse("还没进直播间，没声音很正常", audio.silent.value)

        repeat(10) { audio.append(nothing, rate, inRoom = true) }
        audio.append(nothing, rate, inRoom = false)
        repeat(LiveAudio.RECENT_SECONDS - 11) { audio.append(nothing, rate, inRoom = true) }
        assertFalse("一晃而过的那 1 秒不算，在直播间里只累计了 19 秒", audio.silent.value)
        audio.append(nothing, rate, inRoom = true)
        assertTrue(audio.silent.value)

        repeat(LiveAudio.AWAY_RESET_SECONDS) { audio.append(nothing, rate, inRoom = false) }
        audio.append(nothing, rate, inRoom = true)
        assertFalse("离开一阵再回来，要重新数满才算", audio.silent.value)
    }

    @Test
    fun `sound from outside the live room never counts as what the host said`() {
        val audio = LiveAudio()
        audio.start()
        val feed = ShortArray(rate) { 9000 } // 去直播间的路上，抖音放的是推荐视频的声音
        val host = ShortArray(rate) { 300 }

        repeat(12) { audio.append(feed, rate, inRoom = false) }
        assertNull("还没进直播间，什么都不该留", audio.recent(LiveAudio.RECENT_SECONDS))

        repeat(5) { audio.append(host, rate, inRoom = true) }
        val heard = audio.recent(LiveAudio.RECENT_SECONDS)!!
        assertEquals(rate * 5, heard.size)
        assertTrue("只有进直播间之后的声音", heard.all { it == 300.toShort() })
    }

    @Test
    fun `coming back after a while starts over but a blink does not`() {
        val audio = LiveAudio()
        audio.start()
        val before = ShortArray(rate) { 300 }
        val elsewhere = ShortArray(rate) { 9000 }
        val after = ShortArray(rate) { 600 }

        repeat(10) { audio.append(before, rate) }
        repeat(LiveAudio.AWAY_RESET_SECONDS - 1) { audio.append(elsewhere, rate, inRoom = false) }
        repeat(4) { audio.append(after, rate) }
        val kept = audio.recent(LiveAudio.RECENT_SECONDS)!!
        assertEquals("一晃而过：之前的还留着，中间那段不留", rate * 14, kept.size)
        assertTrue(kept.none { it == 9000.toShort() })
        assertEquals(300.toShort(), kept.first())
        assertEquals(600.toShort(), kept.last())

        repeat(LiveAudio.AWAY_RESET_SECONDS) { audio.append(elsewhere, rate, inRoom = false) }
        repeat(4) { audio.append(after, rate) }
        val fresh = audio.recent(LiveAudio.RECENT_SECONDS)!!
        assertEquals("离开够久再回来：只剩回来之后的", rate * 4, fresh.size)
        assertTrue(fresh.all { it == 600.toShort() })
    }
}
