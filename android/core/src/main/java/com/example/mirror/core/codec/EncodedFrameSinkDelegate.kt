package com.example.mirror.core.codec

import android.media.MediaCodec
import android.media.MediaFormat

/**
 * 打破 MirrorEncoder ↔ MirrorPipeline 的构造循环：
 * encoder 构造时先拿这个代理，Service 启动时再把真正的消费者绑进来。
 */
class EncodedFrameSinkDelegate : EncodedFrameSink {
    @Volatile
    var target: EncodedFrameSink? = null

    override fun onFormatChanged(format: MediaFormat) {
        target?.onFormatChanged(format)
    }

    override fun onEncodedFrame(data: ByteArray, info: MediaCodec.BufferInfo) {
        target?.onEncodedFrame(data, info)
    }

    override fun onError(e: Throwable) {
        target?.onError(e)
    }
}
