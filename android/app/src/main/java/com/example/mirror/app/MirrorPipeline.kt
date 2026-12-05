package com.example.mirror.app

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import com.example.mirror.core.api.CaptureRequest
import com.example.mirror.core.codec.CodecConfig
import com.example.mirror.core.codec.EncodedFrameSink
import com.example.mirror.core.codec.MirrorEncoder
import com.example.mirror.core.rtp.RtpPacketizer
import com.example.mirror.core.rtp.UdpSender

/** app 层组装件：encoder → RTP → UDP。core 不持有任何远端地址。 */
class MirrorPipeline(
    private val encoder: MirrorEncoder,
    private val packetizer: RtpPacketizer,
    private val sender: UdpSender,
    private val cfg: CodecConfig,
) : EncodedFrameSink {
    var onEncoderError: (Throwable) -> Unit = {}

    fun prepare(req: CaptureRequest): Surface = encoder.prepare(req, cfg)

    fun start() = encoder.start()

    fun requestSyncFrame() = encoder.requestSyncFrame()

    /** 静默重建：释放 codec 后重新 prepare，VD 与 Surface 一起换（§9.2）。 */
    fun restart(req: CaptureRequest): Surface {
        encoder.release()
        return encoder.prepare(req, cfg)
    }

    /** 只释放编码器；UdpSender 是进程内单例，socket 由进程生命周期管理，Service 重启不重建。 */
    fun close() {
        encoder.release()
    }

    override fun onFormatChanged(format: MediaFormat) {
        val sps = copyCsd(format, "csd-0")
        val pps = copyCsd(format, "csd-1")
        if (sps != null && pps != null) packetizer.setParameterSets(sps, pps)
    }

    override fun onEncodedFrame(data: ByteArray, info: MediaCodec.BufferInfo) {
        val isKey = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
        val packets = packetizer.packetize(data, info.presentationTimeUs, isKey)
        sender.send(packets, isKey)
    }

    override fun onError(e: Throwable) {
        onEncoderError(e)
    }

    private fun copyCsd(format: MediaFormat, key: String): ByteArray? {
        val bb = format.getByteBuffer(key) ?: return null
        val dup = bb.duplicate()
        dup.rewind()
        val out = ByteArray(dup.remaining())
        dup.get(out)
        return out
    }
}
