package com.example.mirror.app

import com.example.mirror.core.session.ControlFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.EOFException
import java.net.ServerSocket
import java.net.Socket

/**
 * TCP 38522 控制通道服务端（§5.3 / §6.2）：接收触控帧与冗余 PLI，
 * 帧格式为 4 字节大端长度 + ControlFrame.encode()。
 *
 * 已知简化：单会话互斥、nonce + HMAC 独立鉴权、失败限速（§6.3）需在正式版补上，
 * 当前实现只保证 G4/S5 联调链路可跑通。
 */
class ControlServer(
    private val port: Int,
    private val scope: CoroutineScope,
    private val onFrame: (ControlFrame) -> Unit,
) {
    @Volatile
    private var running = false
    private var server: ServerSocket? = null

    fun start() {
        running = true
        scope.launch(Dispatchers.IO) {
            // 绑定端口放在 IO 线程，避免主线程做网络操作
            val s = runCatching { ServerSocket(port) }.getOrElse { return@launch }
            server = s
            while (running && isActive) {
                val client = runCatching { s.accept() }.getOrNull() ?: break
                if (!running) {
                    client.close()
                    break
                }
                scope.launch(Dispatchers.IO) { handle(client) }
            }
        }
    }

    private fun handle(client: Socket) {
        DataInputStream(client.getInputStream()).use { input ->
            while (running) {
                val len = try {
                    input.readInt()
                } catch (e: EOFException) {
                    break
                } catch (e: Exception) {
                    break
                }
                if (len <= 0 || len > 64 * 1024) break
                val bytes = ByteArray(len)
                input.readFully(bytes)
                ControlFrame.decode(bytes)?.let(onFrame)
            }
        }
        runCatching { client.close() }
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
    }
}
