package com.example.mirror.core.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * UDP 广播发现（§6.1 的 1~4 步）最小实现。
 * G4 第一步用固定 IP 时可完全不启动它；token 永不进广播包明文。
 */
class DiscoveryClient(
    private val port: Int,
    private val deviceId: String,
    private val onPeer: (InetAddress) -> Unit,
) {
    @Volatile
    private var running = false
    private var socket: DatagramSocket? = null

    fun start(scope: CoroutineScope) {
        running = true
        socket = DatagramSocket().apply { broadcast = true }

        scope.launch(Dispatchers.IO) {
            val frame = ControlFrame(ControlTypes.DISCOVER, 0, deviceId.toByteArray()).encode()
            while (running && isActive) {
                runCatching {
                    socket?.send(
                        DatagramPacket(frame, frame.size, InetAddress.getByName("255.255.255.255"), port)
                    )
                }
                delay(1000)
            }
        }

        scope.launch(Dispatchers.IO) {
            val buf = ByteArray(512)
            while (running && isActive) {
                runCatching {
                    val p = DatagramPacket(buf, buf.size)
                    socket?.receive(p)
                    val f = ControlFrame.decode(buf.copyOf(p.length)) ?: return@runCatching
                    if (f.type == ControlTypes.ANNOUNCE) onPeer(p.address)
                }
            }
        }
    }

    fun stop() {
        running = false
        socket?.close()
        socket = null
    }
}
