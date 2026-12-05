package com.example.mirror.capture.normal

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import com.example.mirror.core.api.CaptureFailedException
import com.example.mirror.core.api.CaptureMode
import com.example.mirror.core.api.CaptureRequest
import com.example.mirror.core.api.Consent
import com.example.mirror.core.api.ConsentDeniedException
import com.example.mirror.core.api.ConsentRepository
import com.example.mirror.core.api.ScreenSession
import com.example.mirror.core.api.ScreenSource
import com.example.mirror.core.api.SourceState
import com.example.mirror.core.api.StopReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicReference

/**
 * normal 形态采集实现。Android 14+ 每个会话（一次 createVirtualDisplay）都要重新取 consent，
 * 因此每次 acquire() 都重新向 ConsentRepository 索取，绝不缓存 Intent / token。
 *
 * API 34 起 Content Recording 强制要求 createVirtualDisplay() 之前先 registerCallback()，
 * 否则抛 IllegalStateException("Must register a callback before starting capture")。
 * 回调必须先于 session 存在，故用 AtomicReference 把 onStop 事件桥接到稍后挂上的 listener。
 */
class MediaProjectionSource(
    context: Context,
    private val repo: ConsentRepository,
) : ScreenSource {
    private val appContext = context.applicationContext
    private val mpm = appContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    private val _state = MutableStateFlow<SourceState>(SourceState.Idle)
    override val state: StateFlow<SourceState> = _state

    override suspend fun acquire(req: CaptureRequest, sink: Surface): ScreenSession {
        _state.value = SourceState.AwaitingConsent
        val consent = repo.await()
        if (consent !is Consent.Granted) {
            _state.value = SourceState.Stopped(StopReason.UserRevoked)
            throw ConsentDeniedException()
        }

        // API 34+：同一个 consent token 只能 getMediaProjection / createVirtualDisplay 各一次
        val projection = mpm.getMediaProjection(consent.resultCode, consent.data)
            ?: throw CaptureFailedException("getMediaProjection returned null")

        // Android 14 (API 34)：必须在 createVirtualDisplay() 之前注册，否则直接抛异常。
        // 回调运行在 main looper，而 session 的 listener 由 Service 协程挂载，故用原子引用保证可见性。
        val stoppedListener = AtomicReference<((StopReason) -> Unit)?>(null)
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                val reason = StopReason.ProjectionStopped
                _state.value = SourceState.Stopped(reason)
                stoppedListener.get()?.invoke(reason)
            }
        }
        projection.registerCallback(callback, Handler(Looper.getMainLooper()))

        val flags = when (req.mode) {
            CaptureMode.MIRROR -> DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
            CaptureMode.PRESENTATION ->
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        } or if (req.secure) DisplayManager.VIRTUAL_DISPLAY_FLAG_SECURE else 0

        // VD 尺寸固定 == codec 尺寸；旋转由系统等比缩放，禁止 resize / 重建（§4.2）
        val vd = try {
            projection.createVirtualDisplay(
                "ScreenMirror",
                req.width,
                req.height,
                req.dpi,
                flags,
                sink,
                null,
                null,
            )
        } catch (e: Throwable) {
            projection.unregisterCallback(callback)
            projection.stop()
            throw e
        }
        if (vd == null) {
            projection.unregisterCallback(callback)
            projection.stop()
            throw CaptureFailedException("createVirtualDisplay failed")
        }

        _state.value = SourceState.Running(vd.display.displayId)
        return MediaProjectionSession(vd, projection, callback, stoppedListener)
    }

    private class MediaProjectionSession(
        private val vd: VirtualDisplay,
        private val projection: MediaProjection,
        private val callback: MediaProjection.Callback,
        private val stoppedListener: AtomicReference<((StopReason) -> Unit)?>,
    ) : ScreenSession {
        override val display: Display get() = vd.display
        override val requiresReconsent: Boolean = true

        override fun setOnStopped(listener: (StopReason) -> Unit) {
            stoppedListener.set(listener)
        }

        override fun close() {
            projection.unregisterCallback(callback)
            vd.release()
            projection.stop()
        }
    }
}
