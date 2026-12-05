package com.example.mirror.core.rtp

import com.example.mirror.core.util.Bytes
import java.io.ByteArrayOutputStream

/**
 * RTP → 完整 access unit。
 * 关键规则（§5.2）：检测到 seq 跳变立即丢弃正在组装的整个 AU，
 * 直到收到下一个 IDR 才恢复喂入解码器，绝不把残缺 NAL 交给 MediaCodec。
 */
class RtpDepacketizer(
    private val onAccessUnit: (ByteArray, Long) -> Unit,
    private val onSeqJump: () -> Unit,
) {
    private var expectedSeq: Int? = null
    private val nalus = ArrayList<ByteArray>()
    private val fu = ByteArrayOutputStream()
    private var fuActive = false
    private var discarding = false

    fun reset() {
        expectedSeq = null
        discardCurrent()
        discarding = false
    }

    fun onPacket(packet: ByteArray) {
        if (packet.size < RtpConstants.RTP_HEADER_SIZE + 1) return
        val pt = packet[1].toInt() and 0x7F
        if (pt != RtpConstants.PAYLOAD_TYPE_H264) return

        val seq = Bytes.readShort(packet, 2)
        val marker = (packet[1].toInt() and 0x80) != 0
        val ts = Bytes.readInt(packet, 4)

        val expected = expectedSeq
        if (expected != null && seq != expected) {
            discardCurrent()
            discarding = true
            onSeqJump()
        }
        expectedSeq = (seq + 1) and 0xFFFF

        val naluType = packet[12].toInt() and 0x1F
        val isFuA = naluType == RtpConstants.NALU_TYPE_FU_A
        val fuHeader = if (isFuA && packet.size > 13) packet[13].toInt() and 0xFF else 0
        val isIdr = if (isFuA) {
            (fuHeader and 0x80) != 0 && (fuHeader and 0x1F) == RtpConstants.NALU_TYPE_IDR
        } else {
            naluType == RtpConstants.NALU_TYPE_IDR
        }

        if (discarding) {
            if (!isIdr) return
            discarding = false
            discardCurrent()
        }

        if (isFuA) {
            val start = (fuHeader and 0x80) != 0
            val end = (fuHeader and 0x40) != 0
            if (start) {
                fu.reset()
                // 重建原 NALU header：F|NRI 来自 FU indicator，type 来自 FU header
                fu.write((packet[12].toInt() and 0xE0) or (fuHeader and 0x1F))
                fuActive = true
            } else if (!fuActive) {
                discardCurrent()
                return
            }
            fu.write(packet, 14, packet.size - 14)
            if (end) {
                nalus.add(fu.toByteArray())
                fu.reset()
                fuActive = false
            }
        } else {
            nalus.add(packet.copyOfRange(12, packet.size))
        }

        if (marker) flush(ts)
    }

    /** 拼回 Annex B（0x00000001 + NALU），解码器可直接 feed。 */
    private fun flush(ts: Long) {
        if (nalus.isEmpty()) return
        val out = ByteArrayOutputStream()
        nalus.forEach { n ->
            out.write(startCode, 0, startCode.size)
            out.write(n, 0, n.size)
        }
        onAccessUnit(out.toByteArray(), ts)
        nalus.clear()
        fu.reset()
        fuActive = false
    }

    private fun discardCurrent() {
        nalus.clear()
        fu.reset()
        fuActive = false
    }

    private val startCode = byteArrayOf(0, 0, 0, 1)
}
