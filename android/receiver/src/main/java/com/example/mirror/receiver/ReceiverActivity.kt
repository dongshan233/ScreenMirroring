package com.example.mirror.receiver

import android.media.MediaFormat
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.example.mirror.core.codec.FrameDecoder
import com.example.mirror.core.rtp.RtpDepacketizer
import com.example.mirror.core.rtp.RtpReceiver
import com.example.mirror.core.touch.CoordinateMapper
import com.example.mirror.core.touch.TouchEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 接收端普通 App：UDP 38521 收流 → 异步硬解 → SurfaceView(SCALE_ASPECT_FIT) 渲染。 */
class ReceiverActivity : AppCompatActivity(), SurfaceHolder.Callback {
    private val cfg = ReceiverConfig.codec
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mapper = CoordinateMapper()

    private var decoder: FrameDecoder? = null
    private var rtpReceiver: RtpReceiver? = null
    private var touchSender: TouchSender? = null
    private lateinit var surfaceView: SurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        surfaceView = SurfaceView(this).apply {
            holder.addCallback(this@ReceiverActivity)
            setOnTouchListener { v, e -> onTouch(v, e); true }
        }
        setContentView(surfaceView)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val depacketizer = RtpDepacketizer(
            onAccessUnit = { au, pts -> decoder?.feed(au, pts) },
            onSeqJump = { touchSender?.sendKeyFrameRequest() },
        )
        decoder = FrameDecoder(holder.surface, cfg).apply {
            onOutputFormat = { format -> applyCrop(format) }
            onError = { Log.e(TAG, "decoder error", it) }
            start()
        }
        rtpReceiver = RtpReceiver(
            cfg.rtpPort,
            depacketizer,
            scope,
            onError = { Log.e(TAG, "rtp receiver error", it) },
        ).also { it.start() }

        touchSender = TouchSender(ReceiverConfig.SENDER_HOST, cfg.controlPort)
        scope.launch(Dispatchers.IO) {
            runCatching { touchSender?.connect() }
                .onFailure { Log.w(TAG, "control channel not connected yet: ${it.message}") }
        }
    }

    private fun applyCrop(format: MediaFormat) {
        if (!format.containsKey(MediaFormat.KEY_CROP_LEFT)) return
        // 32/64 对齐机型会经 KEY_CROP_* 暴露 padding，触控映射必须同步校正（§8.2 / §10.4）
        mapper.updateCropFromPixels(
            format.getInteger(MediaFormat.KEY_CROP_LEFT),
            format.getInteger(MediaFormat.KEY_CROP_TOP),
            format.getInteger(MediaFormat.KEY_CROP_RIGHT),
            format.getInteger(MediaFormat.KEY_CROP_BOTTOM),
            cfg.width,
            cfg.height,
        )
    }

    private fun onTouch(v: View, e: MotionEvent) {
        val (x, y) = mapper.map(e.x, e.y, v.width, v.height, cfg.width, cfg.height)
        val te = TouchEvent(
            action = e.action,
            pointerId = e.getPointerId(e.actionIndex),
            x = x,
            y = y,
            pressure = e.pressure,
            eventTime = e.eventTime,
        )
        touchSender?.sendTouch(te)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        rtpReceiver?.stop()
        decoder?.release()
        touchSender?.close()
        rtpReceiver = null
        decoder = null
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MirrorReceiver"
    }
}
