package com.example.mirror.core.session

import com.example.mirror.core.util.Bytes

object ControlTypes {
    const val DISCOVER: Byte = 1
    const val ANNOUNCE: Byte = 2
    const val HELLO: Byte = 3
    const val CHALLENGE: Byte = 4
    const val AUTH: Byte = 5
    const val ACK: Byte = 6
    const val AUTH_FAIL: Byte = 7
    const val KEYFRAME_REQ: Byte = 10
    const val KEYFRAME_ACK: Byte = 11
    const val TOUCH: Byte = 20
    const val PLI: Byte = 21
}

/** 统一帧格式 magic(2) | type(1) | length(2) | seq(4) | payload（原方案 §6.2）。 */
data class ControlFrame(
    val type: Byte,
    val seq: Int,
    val payload: ByteArray = ByteArray(0),
) {
    fun encode(): ByteArray {
        val b = ByteArray(HEADER_SIZE + payload.size)
        Bytes.putShort(b, 0, MAGIC)
        b[2] = type
        Bytes.putShort(b, 3, payload.size)
        Bytes.putInt(b, 5, seq.toLong() and 0xFFFF_FFFFL)
        System.arraycopy(payload, 0, b, HEADER_SIZE, payload.size)
        return b
    }

    companion object {
        const val HEADER_SIZE = 9
        const val MAGIC = 0x4D52 // "MR"

        fun decode(b: ByteArray): ControlFrame? {
            if (b.size < HEADER_SIZE) return null
            if (Bytes.readShort(b, 0) != MAGIC) return null
            val len = Bytes.readShort(b, 3)
            if (len < 0 || b.size < HEADER_SIZE + len) return null
            return ControlFrame(
                type = b[2],
                seq = Bytes.readInt(b, 5).toInt(),
                payload = b.copyOfRange(HEADER_SIZE, HEADER_SIZE + len),
            )
        }
    }
}
