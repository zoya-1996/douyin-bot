package com.livehelper.app.service

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 帮用户开启无障碍服务：跳转到开关、检测状态、（授权过的话）直接写系统设置开启。 */
object AccessibilitySetup {

    /** 直接打开某个无障碍服务的详情页（带开关），AOSP 从 Android 12 起支持，部分厂商系统也支持。 */
    private const val ACTION_SERVICE_DETAILS = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"

    /** 系统设置列表页的「滚动并高亮某一项」参数，不认识的系统会忽略。 */
    private const val EXTRA_FRAGMENT_KEY = ":settings:fragment_args_key"
    private const val EXTRA_FRAGMENT_ARGS = ":settings:show_fragment_args"

    fun component(context: Context) = ComponentName(context, LiveAccessibilityService::class.java)

    /** 系统设置里本服务的开关是否是打开的（不代表服务此刻在运行）。 */
    fun isEnabledInSettings(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val mine = component(context)
        return enabled.split(':').any { ComponentName.unflattenFromString(it.trim()) == mine }
    }

    /** 优先打开本服务的开关页，不行再打开无障碍列表并尝试高亮本应用。 */
    fun openServiceSettings(context: Context): Boolean {
        val flat = component(context).flattenToString()
        val details = Intent(ACTION_SERVICE_DETAILS).putExtra(Intent.EXTRA_COMPONENT_NAME, flat)
        val list = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(EXTRA_FRAGMENT_KEY, flat)
            .putExtra(EXTRA_FRAGMENT_ARGS, Bundle().apply { putString(EXTRA_FRAGMENT_KEY, flat) })
        val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(details, list) else listOf(list)
        return startFirst(context, candidates)
    }

    /** 本应用的「应用信息」页：允许受限制的设置、电池 / 自启动都在这里。 */
    fun openAppDetails(context: Context): Boolean =
        startFirst(
            context,
            listOf(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))),
        )

    /** 用 adb 授予过 WRITE_SECURE_SETTINGS 后，可以不进设置直接开启。 */
    fun canEnableDirectly(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun grantCommand(context: Context): String =
        "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"

    /**
     * 把本服务写进系统的已开启列表。如果列表里本来就有、但服务没在运行（被系统清理了），
     * 先移除再加回去，让系统重新绑定。
     */
    suspend fun enableDirectly(context: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mine = component(context)
            val others = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
                .split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() && ComponentName.unflattenFromString(it) != mine }
            if (isEnabledInSettings(context)) {
                Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
                delay(400)
            }
            Settings.Secure.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (others + mine.flattenToString()).joinToString(":"),
            )
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        }.getOrDefault(false)
    }

    private fun startFirst(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
                // 这个系统不支持这种跳转，试下一种
            }
        }
        return false
    }
}

/** 不同品牌系统里，无障碍开关和后台保活设置的位置。 */
data class PhoneGuide(
    val name: String,
    val steps: List<String>,
    val keepAlive: String,
) {
    companion object {
        fun current(): PhoneGuide {
            val id = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
            fun has(vararg keys: String) = keys.any { id.contains(it) }
            return when {
                has("xiaomi", "redmi", "poco") -> PhoneGuide(
                    "小米 / Redmi",
                    listOf("设置", "更多设置", "无障碍", "已下载的应用"),
                    "应用信息 → 省电策略选「无限制」，并打开「自启动」",
                )
                has("honor") -> PhoneGuide(
                    "荣耀",
                    listOf("设置", "辅助功能", "无障碍"),
                    "设置 → 电池 → 应用启动管理，把本应用改为手动管理并全部允许",
                )
                has("huawei") -> PhoneGuide(
                    "华为",
                    listOf("设置", "辅助功能", "无障碍"),
                    "设置 → 电池 → 应用启动管理，把本应用改为手动管理并全部允许",
                )
                has("oppo", "oneplus", "realme") -> PhoneGuide(
                    "OPPO / 一加 / realme",
                    listOf("设置", "系统设置（旧版本叫「其他设置」）", "无障碍", "已下载的应用 / 已安装的服务"),
                    "应用信息 → 耗电管理，允许后台运行和自启动",
                )
                has("vivo", "iqoo") -> PhoneGuide(
                    "vivo / iQOO",
                    listOf("设置", "快捷与辅助", "无障碍", "已安装的服务"),
                    "设置 → 电池 → 后台耗电管理，选「允许后台高耗电」",
                )
                has("samsung") -> PhoneGuide(
                    "三星",
                    listOf("设置", "辅助功能", "已安装的应用"),
                    "应用信息 → 电池选「不受限制」",
                )
                has("meizu") -> PhoneGuide(
                    "魅族",
                    listOf("设置", "辅助功能", "无障碍"),
                    "手机管家 → 权限管理 → 后台管理，允许本应用后台运行",
                )
                else -> PhoneGuide(
                    Build.MANUFACTURER.ifBlank { "当前手机" },
                    listOf("设置", "无障碍", "已下载的应用"),
                    "应用信息 → 电池选「不受限制」",
                )
            }
        }
    }
}
