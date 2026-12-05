package com.example.mirror.receiver

import com.example.mirror.core.session.ControlFrame
import com.example.mirror.core.session.ControlTypes
import com.example.mirror.core.touch.TouchEvent
import com.example.mirror.core.touch.TouchProtocol
import java.io.DataOutputStream
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * TCP 38522 客户端：帧格式 4 字节大端长度 + ControlFrame.encode()。
 *
 * 所有 socket 读写都串行化到单线程 executor：
 *  - onTouch 在主线程触发，直接写 socket 会抛 NetworkOnMainThreadException；
 *  - TOUCH 与 KEYFRAME_REQ 可能来自不同线程，串行化可避免两帧字节交错写坏。
 * 写失败时丢弃连接，下一次 send 自动重连（接收端晚于发送端启动也能自愈）。
 */
class TouchSender(private val host: String, private val port: Int) {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "touch-sender") }
    private val seq = AtomicInteger(0)

    @Volatile private var socket: Socket? = null

    @Volatile private var out: DataOutputStream? = null

    @Volatile private var closed = false

    fun connect() {
        io.execute { ensureConnected() }
    }

    fun send(frame: ControlFrame) {
        io.execute {
            if (closed) return@execute
            val bytes = frame.encode()
            val o = ensureConnected() ?: return@execute
            val ok = runCatching {
                o.writeInt(bytes.size)
                o.write(bytes)
                o.flush()
                true
            }.getOrDefault(false)
            if (!ok) dropConnection()
        }
    }

    fun sendTouch(event: TouchEvent) {
        send(ControlFrame(ControlTypes.TOUCH, seq.getAndIncrement(), TouchProtocol.encode(event)))
    }

    fun sendKeyFrameRequest() {
        send(ControlFrame(ControlTypes.KEYFRAME_REQ, seq.getAndIncrement()))
    }

    /** 只在 io 线程调用。 */
    private fun ensureConnected(): DataOutputStream? {
        out?.let { return it }
        return runCatching {
            val s = Socket(host, port)
            s.tcpNoDelay = true
            socket = s
            DataOutputStream(s.getOutputStream()).also { out = it }
        }.getOrNull()
    }

    /** 只在 io 线程调用。 */
    private fun dropConnection() {
        runCatching { out?.close() }
        runCatching { socket?.close() }
        out = null
        socket = null
    }

    fun close() {
        closed = true
        io.execute {
            dropConnection()
        }
        io.shutdown()
    }
}
