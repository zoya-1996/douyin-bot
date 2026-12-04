package com.livehelper.app.data

import android.content.Context
import android.provider.Settings
import com.livehelper.app.core.LicenseKey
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
    val sessionMark = SessionMark(context)
    val license = LicenseKey()
    val licenseStore = LicenseStore(context)

    /** 本机设备号：授权密钥靠它绑定设备。取 ANDROID_ID（重装不变，恢复出厂设置会变）。 */
    private val hardwareId =
        runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }
            .getOrNull().orEmpty()
    val deviceTag: Int = LicenseKey.deviceTagOf(hardwareId)
    val deviceCode: String = LicenseKey.deviceCode(deviceTag)

    /** 在屏幕上弹一句提示的办法，无障碍服务连上后由它提供（人在抖音里也看得到）。 */
    @Volatile
    var toaster: ((String) -> Unit)? = null

    /**
     * 互动停住了、需要人知道的情况：写进记录，同时在屏幕上提示一句。
     * 人这时在抖音里，不提示的话只会觉得「怎么没动静了」，得切回来翻记录才知道原因。
     */
    fun alert(text: String, brief: String = text) {
        events.system(text)
        toaster?.invoke("互动助手：$brief")
    }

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
