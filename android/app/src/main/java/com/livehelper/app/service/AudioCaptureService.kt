package com.livehelper.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.livehelper.app.MainActivity
import com.livehelper.app.R
import com.livehelper.app.core.DouyinLauncher
import com.livehelper.app.core.LiveAudio
import com.livehelper.app.data.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.max

/**
 * 录抖音直播间的声音（系统的「播放内容捕获」，需要用户给一次录屏授权）。只取声音、不录画面，
 * 而且声音只待在内存里，从不写文件：自动评论开着时一直录，把最近 30 秒放进 [LiveAudio] 的环形缓冲，
 * 供评论引擎转成文字；自动评论一关就停，缓冲清零。
 *
 * Android 14 起，必须先以 mediaProjection 类型进入前台，才能用授权换取 MediaProjection。
 */
class AudioCaptureService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private var generation = 0

    @Volatile
    private var projectionRevoked = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = AppGraph.get(this)
        if (intent?.action == ACTION_STOP) {
            if (job?.isActive == true) job?.cancel() else shutDown()
            return START_NOT_STICKY
        }

        startInForeground()
        // 已经在收听了，重复的请求不用理会
        if (job?.isActive == true) return START_NOT_STICKY

        val projection = obtainProjection(intent)
        if (projection == null) {
            val reason = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                "系统内录需要 Android 10 及以上"
            } else {
                "没有拿到录屏授权，请重试"
            }
            graph.events.system("无法收听直播声音：$reason")
            shutDown()
            return START_NOT_STICKY
        }

        val mine = ++generation
        projectionRevoked = false
        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    if (generation == mine) {
                        projectionRevoked = true
                        job?.cancel()
                    }
                }
            },
            mainHandler,
        )
        job = scope.launch {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runListen(graph, projection)
            } finally {
                runCatching { projection.stop() }
                // 收尾期间如果已经开始了新的一次收听，不能把它也一起停掉
                mainHandler.post { if (generation == mine) shutDown() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun obtainProjection(intent: Intent?): MediaProjection? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || intent == null) return null
        val code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java) ?: return null
        return runCatching {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        }.getOrNull()
    }

    // ------------------------------------------------------------------ 收听

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun runListen(graph: AppGraph, projection: MediaProjection) {
        var problem: String? = null
        var seenEnabled = false
        var silenceReported = false
        graph.audio.start()
        graph.events.system("开始收听直播声音：只在内存里保留最近 ${LiveAudio.KEEP_SECONDS} 秒，不保存录音")
        try {
            capture(projection) { buffer, count, elapsedMs ->
                graph.audio.append(buffer, count, inRoom = graph.runtime.state.value.liveInFront)
                // 一直录不到声音（直播间静音，或抖音 / 系统不让内录）时评论只会悄悄地不参考语音，
                // 所以要说一声；每次收听只提醒一回
                if (!silenceReported && graph.audio.silent.value) {
                    silenceReported = true
                    graph.events.system(
                        "已经 ${LiveAudio.RECENT_SECONDS} 秒没有录到直播间的声音：可能是直播间静音了，" +
                            "也可能是抖音或系统不允许内录。录到声音之前，评论不会参考主播语音",
                    )
                }
                // 自动评论关掉（或迟迟没开起来）就不再听
                val enabled = graph.runtime.state.value.commentEnabled
                if (enabled) seenEnabled = true
                enabled || (!seenEnabled && elapsedMs < ENABLE_GRACE_MS)
            }
        } catch (e: CancellationException) {
            if (projectionRevoked) problem = "录屏授权已结束"
            throw e
        } catch (e: Exception) {
            problem = e.message ?: e.javaClass.simpleName
        } finally {
            graph.audio.stop()
            graph.events.system(
                if (problem == null) {
                    "已停止收听直播声音，内存里的声音已清除"
                } else {
                    "已停止收听直播声音（$problem），之后的评论不再参考主播语音"
                },
            )
        }
    }

    // ------------------------------------------------------------------ 录音

    /** 持续读取抖音的播放声音，每 100ms 交给 [onChunk] 一次，它返回 false 时结束。 */
    @SuppressLint("MissingPermission") // 下面先检查了 RECORD_AUDIO
    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun capture(
        projection: MediaProjection,
        onChunk: (buffer: ShortArray, count: Int, elapsedMs: Long) -> Boolean,
    ) = withContext(Dispatchers.IO) {
        val granted = ContextCompat.checkSelfPermission(
            this@AudioCaptureService,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) throw IOException("没有录音权限")

        val sampleRate = LiveAudio.SAMPLE_RATE
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .apply { douyinUid()?.let { addMatchingUid(it) } } // 只录抖音，别的应用的声音不算
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val record = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(max(minBuffer, sampleRate) * 2)
            .setAudioPlaybackCaptureConfig(config)
            .build()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IOException("无法初始化内录")
        }

        record.startRecording()
        try {
            val buffer = ShortArray(sampleRate / 10)
            val startedAt = SystemClock.elapsedRealtime()
            while (true) {
                ensureActive()
                val read = record.read(buffer, 0, buffer.size)
                if (read < 0) throw IOException("读取音频出错（错误码 $read）")
                if (!onChunk(buffer, read, SystemClock.elapsedRealtime() - startedAt)) break
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    private fun douyinUid(): Int? {
        val pkg = DouyinLauncher.installedPackage(this) ?: return null
        return runCatching { packageManager.getApplicationInfo(pkg, 0).uid }.getOrNull()
    }

    // ------------------------------------------------------------------ 前台通知

    private fun shutDown() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "直播声音", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("正在收听直播声音，用来生成评论（不保存录音）")
            .setContentIntent(open)
            .addAction(0, "停止", stop)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        private const val ENABLE_GRACE_MS = 15_000L
        private const val CHANNEL_ID = "audio_capture"
        private const val NOTIFICATION_ID = 41
        private const val ACTION_STOP = "com.livehelper.app.action.STOP_AUDIO"
        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_DATA = "data"

        /** 用录屏授权的结果开始收听。 */
        fun listenIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, AudioCaptureService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
    }
}
