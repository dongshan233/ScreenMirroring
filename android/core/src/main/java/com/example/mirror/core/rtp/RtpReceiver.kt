package com.example.mirror.core.rtp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketTimeoutException

/** 接收端 UDP 收包循环。soTimeout 让循环能响应取消；收到的包一律交给 RtpDepacketizer。 */
class RtpReceiver(
    private val port: Int,
    private val depacketizer: RtpDepacketizer,
    private val scope: CoroutineScope,
    private val onError: (Throwable) -> Unit = {},
) {
    private var socket: DatagramSocket? = null
    private var job: Job? = null

    fun start() {
        val s = DatagramSocket(port).apply {
            soTimeout = 200
            reuseAddress = true
        }
        socket = s
        job = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(2048)
            while (isActive) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    depacketizer.onPacket(buf.copyOf(p.length))
                } catch (e: SocketTimeoutException) {
                    continue
                } catch (e: Exception) {
                    if (isActive) onError(e)
                    break
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        socket?.close()
        socket = null
        depacketizer.reset()
    }
}
