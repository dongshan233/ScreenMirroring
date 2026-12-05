package com.example.mirror.core.rtp

import com.example.mirror.core.util.Bytes
import java.util.Random
import kotlin.math.min

/**
 * RFC 6184 打包：单 NALU / FU-A（MTU 1200）。
 * 每个关键帧前重发 SPS/PPS（§5.1），保证新接收端能立刻解出画面。
 */
class RtpPacketizer(
    private val mtu: Int,
    private val clockHz: Int,
    private val ssrc: Int = Random().nextInt(),
) {
    private var seq = Random().nextInt(0xFFFF)
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null

    /** 由 MirrorEncoder.onFormatChanged 的 csd-0 / csd-1 注入。 */
    fun setParameterSets(sps: ByteArray, pps: ByteArray) {
        this.sps = sps
        this.pps = pps
    }

    /** @param annexB MediaCodec 输出的 Annex B 字节流，可能含多个 NALU（SPS/PPS/IDR 同帧） */
    fun packetize(annexB: ByteArray, presentationTimeUs: Long, isKeyFrame: Boolean): List<ByteArray> {
        val ts = ((presentationTimeUs * clockHz) / 1_000_000L) and 0xFFFF_FFFFL
        val nalus = splitAnnexB(annexB)
        if (nalus.isEmpty()) return emptyList()

        val out = ArrayList<ByteArray>()
        if (isKeyFrame) {
            sps?.let { out.addAll(packSingle(it, ts, marker = false)) }
            pps?.let { out.addAll(packSingle(it, ts, marker = false)) }
        }
        nalus.forEachIndexed { i, nalu ->
            val last = i == nalus.lastIndex
            if (nalu.size + RtpConstants.RTP_HEADER_SIZE <= mtu) {
                out.addAll(packSingle(nalu, ts, marker = last))
            } else {
                out.addAll(packFuA(nalu, ts, marker = last))
            }
        }
        return out
    }

    private fun packSingle(nalu: ByteArray, ts: Long, marker: Boolean): List<ByteArray> {
        val packet = ByteArray(RtpConstants.RTP_HEADER_SIZE + nalu.size)
        writeHeader(packet, marker, ts)
        System.arraycopy(nalu, 0, packet, RtpConstants.RTP_HEADER_SIZE, nalu.size)
        return listOf(packet)
    }

    private fun packFuA(nalu: ByteArray, ts: Long, marker: Boolean): List<ByteArray> {
        val headerByte = nalu[0].toInt()
        val nri = headerByte and 0xE0
        val originalType = headerByte and 0x1F
        val payload = nalu.copyOfRange(1, nalu.size)
        val maxPayload = mtu - RtpConstants.RTP_HEADER_SIZE - 2
        if (maxPayload <= 0) return emptyList()

        val out = ArrayList<ByteArray>()
        var offset = 0
        while (offset < payload.size) {
            val len = min(maxPayload, payload.size - offset)
            val start = offset == 0
            val end = offset + len >= payload.size
            val packet = ByteArray(RtpConstants.RTP_HEADER_SIZE + 2 + len)
            writeHeader(packet, marker && end, ts)
            packet[12] = (nri or RtpConstants.NALU_TYPE_FU_A).toByte()
            packet[13] = ((if (start) 0x80 else 0) or (if (end) 0x40 else 0) or originalType).toByte()
            System.arraycopy(payload, offset, packet, 14, len)
            out.add(packet)
            offset += len
        }
        return out
    }

    private fun writeHeader(b: ByteArray, marker: Boolean, ts: Long) {
        b[0] = 0x80.toByte() // V=2, P=0, X=0, CC=0
        b[1] = (RtpConstants.PAYLOAD_TYPE_H264 or (if (marker) 0x80 else 0)).toByte()
        val s = seq and 0xFFFF
        Bytes.putShort(b, 2, s)
        seq = (seq + 1) and 0xFFFF
        Bytes.putInt(b, 4, ts)
        Bytes.putInt(b, 8, ssrc.toLong() and 0xFFFF_FFFFL)
    }

    /** 按 0x000001 / 0x00000001 起始码切分 Annex B。 */
    private fun splitAnnexB(data: ByteArray): List<ByteArray> {
        if (data.isEmpty()) return emptyList()
        val starts = ArrayList<Pair<Int, Int>>() // (NALU 起始, 起始码长度)
        var i = 0
        while (i < data.size - 2) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                when {
                    i + 2 < data.size && data[i + 2] == 1.toByte() -> {
                        starts.add((i + 3) to 3); i += 3
                    }
                    i + 3 < data.size && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte() -> {
                        starts.add((i + 4) to 4); i += 4
                    }
                    else -> i++
                }
            } else i++
        }
        if (starts.isEmpty()) return listOf(data)
        val result = ArrayList<ByteArray>()
        for (k in starts.indices) {
            val from = starts[k].first
            val to = if (k + 1 < starts.size) starts[k + 1].first - starts[k + 1].second else data.size
            if (to > from) result.add(data.copyOfRange(from, to))
        }
        return result
    }
}
