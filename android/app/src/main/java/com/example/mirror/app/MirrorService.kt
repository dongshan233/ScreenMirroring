package com.example.mirror.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.view.View
import com.example.mirror.core.api.CaptureRequest
import com.example.mirror.core.api.ScreenSession
import com.example.mirror.core.api.ScreenSource
import com.example.mirror.core.api.StopReason
import com.example.mirror.core.codec.CodecConfig
import com.example.mirror.core.codec.EncodedFrameSinkDelegate
import com.example.mirror.core.recovery.RecoveryController
import com.example.mirror.core.session.ControlFrame
import com.example.mirror.core.session.ControlTypes
import com.example.mirror.core.touch.TouchDispatcher
import com.example.mirror.core.touch.TouchProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * 发送端前台服务。Android 14+ 要求 startForeground() 早于 createVirtualDisplay()，
 * 因此 VD / codec / socket / 控制通道全部放在这里，Activity 只负责触发（§3.4）。
 */
class MirrorService : Service() {
    private val source: ScreenSource by inject()
    private val pipeline: MirrorPipeline by inject()
    private val sinkDelegate: EncodedFrameSinkDelegate by inject()
    private val req: CaptureRequest by inject()
    private val cfg: CodecConfig by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var session: ScreenSession? = null
    private lateinit var recovery: RecoveryController

    /** 模式 A 无注入目标；启用模式 B 时改为 Presentation 的 decorView（§10.2）。 */
    private var presentationRoot: View? = null
    private val touchDispatcher = TouchDispatcher { presentationRoot }

    private val controlServer by lazy {
        ControlServer(cfg.controlPort, scope) { frame -> onControlFrame(frame) }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIF_ID, runningNotification())

        recovery = RecoveryController(
            onSilentRestart = { restartCapture() },
            onConsentRequired = { showConsentRequired(it) },
            onRequestSyncFrame = { pipeline.requestSyncFrame() },
        )
        sinkDelegate.target = pipeline
        pipeline.onEncoderError = { recovery.onEncoderError() }
        controlServer.start()

        scope.launch { startCapture() }
    }

    private suspend fun startCapture() {
        try {
            val surface = pipeline.prepare(req)
            // normal 在此挂起等待授权；system 立即返回。上层代码无需区分。
            val s = source.acquire(req, surface)
            session = s
            s.setOnStopped { reason -> recovery.onCaptureStopped(s, reason) }
            pipeline.start()
            pipeline.requestSyncFrame() // 会话建立即请求 IDR（§5.2）
        } catch (e: Exception) {
            showConsentRequired(StopReason.Fatal(e))
        }
    }

    /** 仅 requiresReconsent=false（system）会走到这里，静默重建、不弹任何框。 */
    private fun restartCapture() {
        scope.launch {
            session?.close()
            try {
                val surface = pipeline.restart(req)
                val s = source.acquire(req, surface)
                session = s
                s.setOnStopped { reason -> recovery.onCaptureStopped(s, reason) }
                pipeline.start()
                pipeline.requestSyncFrame()
            } catch (e: Exception) {
                showConsentRequired(StopReason.Fatal(e))
            }
        }
    }

    private fun onControlFrame(frame: ControlFrame) {
        when (frame.type) {
            ControlTypes.KEYFRAME_REQ, ControlTypes.PLI -> pipeline.requestSyncFrame()
            ControlTypes.TOUCH -> TouchProtocol.decode(frame.payload)?.let { touchDispatcher.dispatch(it) }
        }
    }

    /** normal 形态：授权被撤销 / 锁屏 / 状态栏 chip 停止后，只能引导用户重新授权。 */
    private fun showConsentRequired(reason: StopReason) {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("投屏已停止")
            .setContentText("需要重新授权：$reason")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, n)
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        controlServer.stop()
        scope.cancel()
        session?.close()
        session = null
        sinkDelegate.target = null
        pipeline.close()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "投屏", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun runningNotification(): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("投屏运行中")
            .build()

    companion object {
        private const val CHANNEL = "mirror"
        private const val NOTIF_ID = 1001
    }
}
