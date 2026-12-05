package com.example.mirror.core.codec

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.util.concurrent.LinkedBlockingQueue

/**
 * 接收端异步硬解（原方案 §8.1）。收到一个完整 access unit 才 feed()，
 * 残缺 AU 由 RtpDepacketizer 丢弃，绝不喂给解码器，避免花屏 / reset。
 */
class FrameDecoder(
    private val surface: Surface,
    private val cfg: CodecConfig,
) {
    private var codec: MediaCodec? = null
    private var handlerThread: HandlerThread? = null
    private val accessUnits = LinkedBlockingQueue<Pair<ByteArray, Long>>()
    private val inputBuffers = LinkedBlockingQueue<Int>()

    var onError: (Throwable) -> Unit = {}
    var onOutputFormat: (MediaFormat) -> Unit = {}

    fun start() {
        check(codec == null) { "FrameDecoder.start() called twice; release() first" }

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, cfg.width, cfg.height).apply {
            // 部分平台按 0 判非法或取极小默认值（原方案 §8.1）
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 * 1024 * 1024)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
        }

        val ht = HandlerThread("MirrorDecoder").apply { start() }
        handlerThread = ht
        val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(mc: MediaCodec, index: Int) {
                inputBuffers.offer(index)
                drain()
            }

            override fun onOutputBufferAvailable(mc: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                mc.releaseOutputBuffer(index, true)
            }

            override fun onError(mc: MediaCodec, e: MediaCodec.CodecException) {
                onError(e)
            }

            override fun onOutputFormatChanged(mc: MediaCodec, format: MediaFormat) {
                onOutputFormat(format)
            }
        }, Handler(ht.looper))

        c.configure(format, surface, null, 0)
        c.start()
        codec = c
    }

    /** @param presentationTimeUs 来自 RTP 时间戳换算，必须单调递增。 */
    fun feed(accessUnit: ByteArray, presentationTimeUs: Long) {
        accessUnits.offer(accessUnit to presentationTimeUs)
        drain()
    }

    /** 把「空闲 input buffer」与「待解码 AU」配对；两者都在时才喂入，天然实现 1~2 帧抖动缓冲。 */
    private fun drain() {
        val c = codec ?: return
        while (true) {
            val index = inputBuffers.poll() ?: return
            val au = accessUnits.poll() ?: run {
                inputBuffers.offer(index)
                return
            }
            val buf = c.getInputBuffer(index) ?: return
            buf.clear()
            buf.put(au.first)
            c.queueInputBuffer(index, 0, au.first.size, au.second, 0)
        }
    }

    fun release() {
        codec?.runCatching { stop(); release() }
        codec = null
        handlerThread?.quitSafely()
        handlerThread = null
        accessUnits.clear()
        inputBuffers.clear()
    }
}
