package com.example.mirror.core.recovery

import com.example.mirror.core.api.ScreenSession
import com.example.mirror.core.api.StopReason

/**
 * 两种形态共用的恢复策略，唯一分支就是 ScreenSession.requiresReconsent：
 * - false（system）→ 静默重建 VD + codec，无弹窗（§9.2）
 * - true （normal）→ 回到授权页
 * 真正的重建动作由 app 层以 lambda 注入，core 不持有 Service / Activity。
 */
class RecoveryController(
    private val onSilentRestart: () -> Unit,
    private val onConsentRequired: (StopReason) -> Unit,
    private val onRequestSyncFrame: () -> Unit,
) {
    fun onCaptureStopped(session: ScreenSession, reason: StopReason) {
        if (session.requiresReconsent) onConsentRequired(reason) else onSilentRestart()
        onRequestSyncFrame()
    }

    /** 编码器异常：系统级采集无会话 token，可直接重启 MirrorEncoder（§9.2）。 */
    fun onEncoderError() {
        onSilentRestart()
        onRequestSyncFrame()
    }

    fun onTransportLost() {
        onSilentRestart()
        onRequestSyncFrame()
    }
}
