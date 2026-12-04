package com.livehelper.app.data

import android.content.Context
import com.livehelper.app.core.LiveAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class Runtime {
    private val _state = MutableStateFlow(RuntimeState())
    val state: StateFlow<RuntimeState> = _state.asStateFlow()

    fun update(block: (RuntimeState) -> RuntimeState) = _state.update(block)
}

/** 界面与无障碍服务跑在同一进程里，通过这一个对象共享配置、记录和运行状态。 */
class AppGraph private constructor(context: Context) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val config = ConfigStore(context)
    val stats = StatsStore(context, ioScope)
    val events = EventLog(context, ioScope)
    val runtime = Runtime()
    val audio = LiveAudio()

    /** 用户从本应用跳去开无障碍的时间（elapsedRealtime），服务连上后据此自动回到本应用。 */
    @Volatile
    var awaitingServiceSince: Long = 0L

    companion object {
        @Volatile
        private var instance: AppGraph? = null

        fun get(context: Context): AppGraph =
            instance ?: synchronized(this) {
                instance ?: AppGraph(context.applicationContext).also { instance = it }
            }
    }
}
