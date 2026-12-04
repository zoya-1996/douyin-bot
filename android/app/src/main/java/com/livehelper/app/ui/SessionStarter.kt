package com.livehelper.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * 「开始」的整套动作：方案里开了「结合主播语音」就先请用户授权收听直播声音（不同意也照常开始，
 * 只是不参考语音），然后交给 [MainViewModel.startSession] 打开互动并进抖音。
 *
 * 返回发起这套动作的函数。还没开无障碍服务时开始不了，会回调 [onNeedsService]，让页面把用户带去开启。
 */
@Composable
fun rememberSessionStarter(
    viewModel: MainViewModel,
    origin: Tab,
    onNeedsService: () -> Unit = {},
): () -> Unit {
    val needsService by rememberUpdatedState(onNeedsService)
    val finish: (StartOutcome) -> Unit = { outcome ->
        if (outcome == StartOutcome.NEEDS_SERVICE) needsService()
    }
    val requestCapture = rememberCaptureRequester(
        onGranted = { resultCode, data ->
            finish(viewModel.startSession(origin, capture = CaptureGrant(resultCode, data)))
        },
        onDenied = { reason -> finish(viewModel.startSession(origin, captureDenied = reason)) },
    )
    return {
        if (viewModel.needsAudioConsent()) requestCapture() else finish(viewModel.startSession(origin))
    }
}
