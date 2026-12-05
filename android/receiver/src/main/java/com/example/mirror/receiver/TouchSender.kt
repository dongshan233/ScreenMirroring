package com.example.mirror.receiver

import com.example.mirror.core.session.ControlFrame
import com.example.mirror.core.session.ControlTypes
import com.example.mirror.core.touch.TouchEvent
import com.example.mirror.core.touch.TouchProtocol
import java.io.DataOutputStream
import java.net.Socket

/** TCP 38522 客户端：帧格式 4 字节大端长度 + ControlFrame.encode()。 */
class TouchSender(private val host: String, private val port: Int) {
    private var socket: Socket? = null
    private var out: DataOutputStream? = null
    private var seq = 0

    fun connect() {
        val s = Socket(host, port)
        socket = s
        out = DataOutputStream(s.getOutputStream())
    }

    fun send(frame: ControlFrame) {
        val o = out ?: return
        val bytes = frame.encode()
        o.writeInt(bytes.size)
        o.write(bytes)
        o.flush()
    }

    fun sendTouch(event: TouchEvent) {
        send(ControlFrame(ControlTypes.TOUCH, seq++, TouchProtocol.encode(event)))
    }

    fun sendKeyFrameRequest() {
        send(ControlFrame(ControlTypes.KEYFRAME_REQ, seq++))
    }

    fun close() {
        runCatching { out?.close() }
        runCatching { socket?.close() }
        out = null
        socket = null
    }
}
