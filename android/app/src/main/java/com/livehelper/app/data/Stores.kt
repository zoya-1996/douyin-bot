package com.livehelper.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 把高频写入合并成最多每 [intervalMs] 一次的落盘。 */
internal class ThrottledSaver(
    private val scope: CoroutineScope,
    private val intervalMs: Long = 2000,
    private val write: () -> Unit,
) {
    private val pending = AtomicBoolean(false)

    fun request() {
        if (!pending.compareAndSet(false, true)) return
        scope.launch {
            delay(intervalMs)
            pending.set(false)
            runCatching(write)
        }
    }
}

class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("plan", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<PlanConfig> = _state.asStateFlow()

    fun save(config: PlanConfig) {
        prefs.edit()
            .putString(KEY_MODE, config.mode.name)
            .putInt(KEY_INTERVAL, config.intervalSec)
            .putString(KEY_WORDS, config.words)
            .putString(KEY_PROMPT, config.prompt)
            .putString(KEY_API_KEY, config.apiKey)
            .putInt(KEY_LIKE_MIN, config.likeMin)
            .putInt(KEY_LIKE_MAX, config.likeMax)
            .putBoolean(KEY_AUTO_LIKE, config.autoLike)
            .putString(KEY_LIKE_STYLE, config.likeStyle.name)
            .putInt(KEY_BURST_MIN, config.burstMin)
            .putInt(KEY_BURST_MAX, config.burstMax)
            .putFloat(KEY_LIKE_X, config.likeX)
            .putFloat(KEY_LIKE_Y, config.likeY)
            .putString(KEY_ROOM_LINK, config.roomLink)
            .putBoolean(KEY_AUDIO_CONTEXT, config.audioContext)
            .apply()
        _state.value = config
    }

    private fun load(): PlanConfig {
        val defaults = PlanConfig()
        val mode = runCatching { CommentMode.valueOf(prefs.getString(KEY_MODE, null) ?: "") }
            .getOrDefault(defaults.mode)
        return PlanConfig(
            mode = mode,
            intervalSec = prefs.getInt(KEY_INTERVAL, defaults.intervalSec),
            words = prefs.getString(KEY_WORDS, null) ?: defaults.words,
            prompt = prefs.getString(KEY_PROMPT, null) ?: defaults.prompt,
            apiKey = prefs.getString(KEY_API_KEY, null) ?: defaults.apiKey,
            likeMin = prefs.getInt(KEY_LIKE_MIN, defaults.likeMin),
            likeMax = prefs.getInt(KEY_LIKE_MAX, defaults.likeMax),
            autoLike = prefs.getBoolean(KEY_AUTO_LIKE, defaults.autoLike),
            likeStyle = runCatching { LikeStyle.valueOf(prefs.getString(KEY_LIKE_STYLE, null) ?: "") }
                .getOrDefault(defaults.likeStyle),
            burstMin = prefs.getInt(KEY_BURST_MIN, defaults.burstMin),
            burstMax = prefs.getInt(KEY_BURST_MAX, defaults.burstMax),
            likeX = prefs.getFloat(KEY_LIKE_X, defaults.likeX),
            likeY = prefs.getFloat(KEY_LIKE_Y, defaults.likeY),
            roomLink = prefs.getString(KEY_ROOM_LINK, null) ?: defaults.roomLink,
            audioContext = prefs.getBoolean(KEY_AUDIO_CONTEXT, defaults.audioContext),
        )
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_INTERVAL = "interval"
        const val KEY_WORDS = "words"
        const val KEY_PROMPT = "prompt"
        const val KEY_API_KEY = "apiKey"
        const val KEY_LIKE_MIN = "likeMin"
        const val KEY_LIKE_MAX = "likeMax"
        const val KEY_AUTO_LIKE = "autoLike"
        const val KEY_LIKE_STYLE = "likeStyle"
        const val KEY_BURST_MIN = "burstMin"
        const val KEY_BURST_MAX = "burstMax"
        const val KEY_LIKE_X = "likeX"
        const val KEY_LIKE_Y = "likeY"
        const val KEY_ROOM_LINK = "roomLink"
        const val KEY_AUDIO_CONTEXT = "audioContext"
    }
}

/**
 * 「互动正开着」的记号，落盘保存。正常关掉互动时会清掉；应用被系统关掉（或闪退）时来不及清，
 * 下次启动看到它还在，就知道上一场是被打断的，而不是自己结束的。
 */
class SessionMark(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    var armed: Boolean
        get() = prefs.getBoolean(KEY_ARMED, false)
        set(value) {
            if (value != armed) prefs.edit().putBoolean(KEY_ARMED, value).apply()
        }

    private companion object {
        const val KEY_ARMED = "armed"
    }
}

/** 已验证通过的授权密钥，落盘保存，下次打开不用再输。 */
class LicenseStore(context: Context) {
    private val prefs = context.getSharedPreferences("license", Context.MODE_PRIVATE)

    var key: String
        get() = prefs.getString(KEY_LICENSE, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_LICENSE, value).apply() }

    fun clear() = prefs.edit().remove(KEY_LICENSE).apply()

    private companion object {
        const val KEY_LICENSE = "key"
    }
}

class StatsStore(context: Context, scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("stats", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        Totals(prefs.getInt(KEY_COMMENTS, 0), prefs.getInt(KEY_LIKES, 0)),
    )
    val state: StateFlow<Totals> = _state.asStateFlow()

    private val saver = ThrottledSaver(scope) {
        val now = _state.value
        prefs.edit().putInt(KEY_COMMENTS, now.comments).putInt(KEY_LIKES, now.likes).apply()
    }

    fun addComment() {
        _state.update { it.copy(comments = it.comments + 1) }
        saver.request()
    }

    fun addLike() {
        _state.update { it.copy(likes = it.likes + 1) }
        saver.request()
    }

    private companion object {
        const val KEY_COMMENTS = "totalComments"
        const val KEY_LIKES = "totalLikes"
    }
}

/** 互动记录：最新的在最前，最多保留 [MAX_EVENTS] 条。同一分钟内连续的点赞合并成一行。 */
class EventLog(context: Context, scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("events", Context.MODE_PRIVATE)
    private val ids = AtomicLong(System.currentTimeMillis())
    private val _state = MutableStateFlow(load())
    val state: StateFlow<List<LogEvent>> = _state.asStateFlow()

    private val saver = ThrottledSaver(scope) { persist(_state.value) }

    fun comment(text: String) = add(EventKind.COMMENT, text)

    fun system(text: String) = add(EventKind.SYSTEM, text)

    fun like() {
        val now = System.currentTimeMillis()
        _state.update { list ->
            val head = list.firstOrNull()
            if (head != null && head.kind == EventKind.LIKE && head.at / MINUTE_MS == now / MINUTE_MS) {
                val merged = head.copy(count = head.count + 1, text = likeText(head.count + 1))
                listOf(merged) + list.drop(1)
            } else {
                (listOf(LogEvent(ids.incrementAndGet(), EventKind.LIKE, likeText(1), now)) + list)
                    .take(MAX_EVENTS)
            }
        }
        saver.request()
    }

    fun clear() {
        _state.value = emptyList()
        saver.request()
    }

    private fun add(kind: EventKind, text: String) {
        val event = LogEvent(ids.incrementAndGet(), kind, text, System.currentTimeMillis())
        _state.update { (listOf(event) + it).take(MAX_EVENTS) }
        saver.request()
    }

    private fun persist(events: List<LogEvent>) {
        val array = JSONArray()
        for (event in events) {
            array.put(
                JSONObject()
                    .put("i", event.id)
                    .put("k", event.kind.name)
                    .put("t", event.text)
                    .put("a", event.at)
                    .put("c", event.count),
            )
        }
        prefs.edit().putString(KEY_EVENTS, array.toString()).apply()
    }

    private fun load(): List<LogEvent> {
        val raw = prefs.getString(KEY_EVENTS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val kind = runCatching { EventKind.valueOf(item.optString("k")) }.getOrNull()
                    ?: return@mapNotNull null
                LogEvent(
                    id = item.optLong("i"),
                    kind = kind,
                    text = item.optString("t"),
                    at = item.optLong("a"),
                    count = item.optInt("c", 1),
                )
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val KEY_EVENTS = "events"
        const val MAX_EVENTS = 150
        const val MINUTE_MS = 60_000L

        fun likeText(count: Int): String =
            if (count <= 1) "为直播间点了一个赞" else "为直播间点了 $count 个赞"
    }
}
