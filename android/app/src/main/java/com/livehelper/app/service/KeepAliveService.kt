package com.livehelper.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.livehelper.app.MainActivity
import com.livehelper.app.R
import com.livehelper.app.data.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 互动开着的时候挂一条常驻通知，把应用留在「前台服务」这一档。
 *
 * 点了「开始」人就去了抖音，本应用退到后台。有的系统（荣耀 / 华为最明显）会把后台应用暂停或直接关掉，
 * 哪怕它的无障碍服务还开着：表现就是进直播间动了几下，之后就再也不动了。带着通知的前台服务不在这类清理的
 * 范围里。互动一关（手动关、直播结束、太久没回直播间），这条通知就跟着消失。
 */
class KeepAliveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = AppGraph.get(this)
        if (intent?.action == ACTION_STOP) {
            graph.events.system("已从通知里停止互动")
            graph.runtime.update { it.copy(commentEnabled = false, likeEnabled = false, generating = false) }
        }
        if (!enterForeground(graph)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (watch == null) {
            watch = scope.launch {
                graph.runtime.state
                    .map { it.commentEnabled || it.likeEnabled }
                    .distinctUntilChanged()
                    .collect { armed -> if (!armed) shutDown() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun shutDown() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** 进不了前台（系统不允许）时返回 false：互动照常进行，只是少了这层保护。 */
    private fun enterForeground(graph: AppGraph): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "互动状态", NotificationManager.IMPORTANCE_LOW),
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
            Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("互动进行中。回到抖音直播间就会继续，点「停止」结束这一场")
            .setContentIntent(open)
            .addAction(0, "停止", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            true
        } catch (e: Exception) {
            graph.events.system("没能挂上常驻通知（${e.message ?: e.javaClass.simpleName}），应用在后台时可能被系统暂停")
            false
        }
    }

    companion object {
        private const val CHANNEL_ID = "keep_alive"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_STOP = "com.livehelper.app.action.STOP_SESSION"

        /** 互动刚打开时调用。只能在本应用还在前台时调（系统不让后台应用启动前台服务）。 */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, KeepAliveService::class.java))
            }
        }
    }
}
