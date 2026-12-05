package com.example.mirror.core.session

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 128-bit token 的挑战响应（§6.1 第 6 步 / §6.3）。
 * UDP 38521 与 TCP 38522 必须各自独立调用，不能沿用「发现阶段已鉴权」的隐式状态。
 */
class TokenAuth(private val token: ByteArray) {
    private val random = SecureRandom()

    fun newNonce(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    fun sign(nonce: ByteArray, sessionId: String): ByteArray =
        hmac(nonce + sessionId.toByteArray(Charsets.UTF_8))

    fun verify(nonce: ByteArray, sessionId: String, provided: ByteArray): Boolean =
        MessageDigest.isEqual(sign(nonce, sessionId), provided)

    private fun hmac(data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(token, "HmacSHA256"))
        return mac.doFinal(data)
    }
}
