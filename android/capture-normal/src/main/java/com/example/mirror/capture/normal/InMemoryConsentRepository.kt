package com.example.mirror.capture.normal

import com.example.mirror.core.api.Consent
import com.example.mirror.core.api.ConsentRepository
import kotlinx.coroutines.channels.Channel

/**
 * 授权 Activity 与采集 Service 之间的进程内通道。
 * 用 Channel 而非 CompletableDeferred：授权结果可能先于 Service 的 await() 到达，
 * UNLIMITED 缓冲保证结果不会丢（Activity 先 deliver 再 startForegroundService）。
 */
class InMemoryConsentRepository : ConsentRepository {
    override val needsUserConsent: Boolean = true
    private val channel = Channel<Consent>(Channel.UNLIMITED)

    override suspend fun await(): Consent = channel.receive()

    override fun deliver(consent: Consent) {
        channel.trySend(consent)
    }

    override fun clear() {
        while (channel.tryReceive().isSuccess) {
            // 丢弃所有未消费的历史授权结果
        }
    }
}
