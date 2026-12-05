package com.example.mirror.core.rtp

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** UDP 发送。IDR 分片按 2~4ms pacing，避免几十 KB 瞬间打满 AP 队列（§5.2）。 */
class UdpSender(
    private val remote: InetAddress,
    private val port: Int,
    private val pacingMs: Long = 2L,
) {
    private val socket = DatagramSocket().apply {
        sendBufferSize = 256 * 1024
    }

    fun send(packets: List<ByteArray>, isKeyFrame: Boolean) {
        packets.forEachIndexed { i, p ->
            if (isKeyFrame && pacingMs > 0 && i > 0) Thread.sleep(pacingMs)
            sendBytes(p)
        }
    }

    fun sendBytes(bytes: ByteArray) {
        socket.send(DatagramPacket(bytes, bytes.size, remote, port))
    }

    fun close() {
        socket.close()
    }
}
