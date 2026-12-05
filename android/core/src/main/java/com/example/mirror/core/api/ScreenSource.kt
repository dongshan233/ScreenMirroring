package com.example.mirror.core.api

import android.view.Display
import android.view.Surface
import kotlinx.coroutines.flow.StateFlow

/**
 * 一次采集会话。两种实现的差异全部收敛在这里：
 * - requiresReconsent = true  → normal，停止后必须回到授权页
 * - requiresReconsent = false → system，可直接静默重建 VD（原方案 §9.2）
 */
interface ScreenSession : AutoCloseable {
    /** 供模式 B 构造 Presentation（原方案 §10.2） */
    val display: Display
    val requiresReconsent: Boolean
    fun setOnStopped(listener: (StopReason) -> Unit)
    override fun close()
}

/** 采集层唯一抽象点。normal 的 acquire 可能挂起等待用户授权，system 立即返回，调用方无需感知。 */
interface ScreenSource {
    val state: StateFlow<SourceState>
    suspend fun acquire(req: CaptureRequest, sink: Surface): ScreenSession
}
