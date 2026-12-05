package com.example.mirror.core.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 会话状态与 KEYFRAME_REQ 可靠化（§5.2 第 3 条：ACK + 200ms 重传 ≤3 次）。
 * 网络收发由 app / receiver 层以 lambda 注入，core 不持有具体 socket。
 */
class SessionManager(
    private val sendControl: (ByteArray) -> Unit,
    private val onKeyFrameRequest: () -> Unit,
    private val auth: TokenAuth,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob()),
) {
    @Volatile
    var sessionId: String = UUID.randomUUID().toString()
        private set

    private var seq = 0
    private val usedNonces = ConcurrentHashMap.newKeySet<String>()

    fun nextFrame(type: Byte, payload: ByteArray = ByteArray(0)): ControlFrame =
        ControlFrame(type, seq++, payload)

    fun newNonce(): ByteArray = auth.newNonce()

    fun sign(nonce: ByteArray, sid: String = sessionId): ByteArray = auth.sign(nonce, sid)

    /** nonce 防重放：已验证过的 nonce 直接拒绝（§6.3）。 */
    fun verify(nonce: ByteArray, sid: String, provided: ByteArray): Boolean {
        val key = nonce.toHex()
        if (!usedNonces.add(key)) return false
        if (!auth.verify(nonce, sid, provided)) {
            usedNonces.remove(key)
            return false
        }
        return true
    }

    /** 对端发来控制帧时调用。 */
    fun onFrame(frame: ControlFrame) {
        when (frame.type) {
            ControlTypes.KEYFRAME_REQ, ControlTypes.PLI -> {
                onKeyFrameRequest()
                sendControl(nextFrame(ControlTypes.KEYFRAME_ACK).encode())
            }
        }
    }

    /** 接收端侧：seq 跳变时调用，带重传；同时立刻本地请求 IDR 兜底。 */
    fun requestKeyFrameWithRetry() {
        val f = nextFrame(ControlTypes.KEYFRAME_REQ)
        scope.launch {
            repeat(3) {
                sendControl(f.encode())
                delay(200)
            }
        }
        onKeyFrameRequest()
    }

    fun rotateSession() {
        sessionId = UUID.randomUUID().toString()
        usedNonces.clear()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
