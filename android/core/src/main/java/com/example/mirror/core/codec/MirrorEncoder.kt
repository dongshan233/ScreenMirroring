package com.example.mirror.core.codec

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.example.mirror.core.api.CaptureRequest
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/** 编码输出的消费者。core:rtp 的 RtpPacketizer 会实现它，app 层只负责连线。 */
interface EncodedFrameSink {
    fun onFormatChanged(format: MediaFormat)
    fun onEncodedFrame(data: ByteArray, info: MediaCodec.BufferInfo)
    fun onError(e: Throwable)
}

/**
 * 发送端编码器（原方案 §4.1）。生命周期：prepare() → start() → requestSyncFrame() → release()。
 * prepare() 返回 codec 的 input Surface，交给 ScreenSource 挂到 VirtualDisplay，实现零拷贝。
 */
class MirrorEncoder(
    private val sink: EncodedFrameSink,
    private val dumpFile: File? = null,
) {
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var dump: FileOutputStream? = null
    private var handlerThread: HandlerThread? = null

    fun prepare(req: CaptureRequest, cfg: CodecConfig): Surface {
        check(codec == null) { "MirrorEncoder.prepare() called twice; release() first" }

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, req.width, req.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, cfg.bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, cfg.frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, cfg.iFrameIntervalSec)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
        }

        val ht = HandlerThread("MirrorEncoder").apply { start() }
        handlerThread = ht
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(mc: MediaCodec, index: Int) = Unit

            override fun onOutputBufferAvailable(mc: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                val buf: ByteBuffer = mc.getOutputBuffer(index) ?: return
                val bytes = ByteArray(info.size)
                buf.position(info.offset)
                buf.limit(info.offset + info.size)
                buf.get(bytes)
                runCatching { dump?.write(bytes) }
                sink.onEncodedFrame(bytes, info)
                mc.releaseOutputBuffer(index, false)
            }

            override fun onError(mc: MediaCodec, e: MediaCodec.CodecException) = sink.onError(e)

            override fun onOutputFormatChanged(mc: MediaCodec, format: MediaFormat) = sink.onFormatChanged(format)
        }, Handler(ht.looper))

        c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = c.createInputSurface()
        codec = c
        inputSurface = surface
        if (dumpFile != null) dump = FileOutputStream(dumpFile)
        return surface
    }

    fun start() {
        codec?.start()
    }

    /** 丢包恢复 / 会话建立 / 链路切换时请求立即 IDR，不重建 VD（原方案 §5.2）。 */
    fun requestSyncFrame() {
        codec?.setParameters(Bundle().apply {
            putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
        })
    }

    fun release() {
        runCatching { dump?.close() }
        dump = null
        inputSurface?.release()
        inputSurface = null
        codec?.runCatching { stop(); release() }
        codec = null
        handlerThread?.quitSafely()
        handlerThread = null
    }
}
