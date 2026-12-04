package com.livehelper.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/**
 * 请用户授权录抖音的声音：先要「录音」权限，再弹系统的录屏授权。
 * 返回一个发起请求的函数；同意后回调 [onGranted]，任何一步没过回调 [onDenied] 并说明原因。
 */
@Composable
fun rememberCaptureRequester(
    onGranted: (resultCode: Int, data: Intent) -> Unit,
    onDenied: (reason: String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val granted by rememberUpdatedState(onGranted)
    val denied by rememberUpdatedState(onDenied)

    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            granted(result.resultCode, data)
        } else {
            denied("没有同意录屏授权")
        }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) projection.launch(captureIntent(context)) else denied("没有「录音」权限")
    }

    return {
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> denied("系统内录需要 Android 10 及以上")
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> projection.launch(captureIntent(context))
            else -> microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

/** Android 14 起录屏授权可以只选一个应用，这里固定成整个屏幕，否则录不到抖音的声音。 */
private fun captureIntent(context: Context): Intent {
    val manager = context.getSystemService(MediaProjectionManager::class.java)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
    } else {
        manager.createScreenCaptureIntent()
    }
}
