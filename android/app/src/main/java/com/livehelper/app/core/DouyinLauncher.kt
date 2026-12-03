package com.livehelper.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri

/** 打开抖音 / 跳进指定直播间。 */
object DouyinLauncher {

    /** 包名 → 该版本的 scheme。 */
    private val PACKAGES = linkedMapOf(
        "com.ss.android.ugc.aweme" to "snssdk1128",
        "com.ss.android.ugc.aweme.lite" to "snssdk2329",
        "com.ss.android.ugc.live" to "snssdk1112",
    )

    private val URL_PATTERN = Regex("https?://[^\\s，。]+")
    private val ROOM_ID_PATTERN = Regex("\\d{6,}")

    fun isDouyin(packageName: CharSequence?): Boolean =
        packageName != null && PACKAGES.containsKey(packageName.toString())

    fun installedPackage(context: Context): String? =
        PACKAGES.keys.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }

    /**
     * [roomInput] 可以是分享文案 / 链接 / 纯数字房间号，也可以留空。
     * 能直达直播间就直达，否则退回到只把抖音拉到前台。没装抖音时返回 false。
     */
    fun open(context: Context, roomInput: String = ""): Boolean {
        val pkg = installedPackage(context) ?: return false
        val input = roomInput.trim()
        val candidates = buildList {
            if (ROOM_ID_PATTERN.matches(input)) {
                add(Intent(Intent.ACTION_VIEW, Uri.parse("${PACKAGES[pkg]}://live?room_id=$input")).setPackage(pkg))
            }
            URL_PATTERN.find(input)?.value?.let { url ->
                add(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg))
            }
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { add(it) }
        }
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: Exception) {
                // 这种跳转方式当前版本不支持，试下一种
            }
        }
        return false
    }
}
