package com.example.mirror.capture.system

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.Display
import android.view.Surface
import com.example.mirror.core.api.CaptureFailedException
import com.example.mirror.core.api.CaptureMode
import com.example.mirror.core.api.CaptureRequest
import com.example.mirror.core.api.ScreenSession
import com.example.mirror.core.api.ScreenSource
import com.example.mirror.core.api.SourceState
import com.example.mirror.core.api.StopReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * system 形态采集实现。平台签名 + CAPTURE_VIDEO_OUTPUT ⇒ 免 MediaProjection、免授权弹窗。
 * 与 MediaProjectionSource 实现同一个 ScreenSource，上层 MirrorService 零改动。
 *
 * 注意：本类只保证「可编译」；granted=true、FLAG_SECURE、静默自愈等必须在目标 ROM 上实测，
 * 且 APK 必须用该 ROM 的 platform.pk8 / platform.x509.pem 签名，否则 granted=false。
 */
class PlatformCaptureSource(context: Context) : ScreenSource {
    private val dm = context.applicationContext
        .getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val _state = MutableStateFlow<SourceState>(SourceState.Idle)
    override val state: StateFlow<SourceState> = _state

    override suspend fun acquire(req: CaptureRequest, sink: Surface): ScreenSession {
        val flags = when (req.mode) {
            CaptureMode.MIRROR ->
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR or
                    if (req.secure) DisplayManager.VIRTUAL_DISPLAY_FLAG_SECURE else 0
            CaptureMode.PRESENTATION ->
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        }
        val vd = dm.createVirtualDisplay(
            "ScreenMirror",
            req.width,
            req.height,
            req.dpi,
            sink,
            flags,
        ) ?: throw CaptureFailedException("createVirtualDisplay failed (check platform signature)")

        _state.value = SourceState.Running(vd.display.displayId)
        return PlatformSession(vd)
    }

    private class PlatformSession(private val vd: VirtualDisplay) : ScreenSession {
        override val display: Display get() = vd.display
        override val requiresReconsent: Boolean = false

        override fun setOnStopped(listener: (StopReason) -> Unit) {
            // 系统级采集无会话 token，不存在 MediaProjection.Callback.onStop()；
            // 异常统一由 Surface / codec 层的 RecoveryController 处理（§9.2）。
        }

        override fun close() = vd.release()
    }
}
