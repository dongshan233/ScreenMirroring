package com.example.mirror.core.api

import android.content.Context
import android.content.Intent

sealed interface Consent {
    /** system 形态：无需授权 */
    data object NotRequired : Consent
    data class Granted(val resultCode: Int, val data: Intent) : Consent
    data object Denied : Consent
}

/**
 * 授权结果在「授权 Activity」与「采集 Service」之间的进程内传递通道。
 * 两种形态各提供一个实现，Koin 以 single 绑定，保证两侧拿到同一实例。
 */
interface ConsentRepository {
    val needsUserConsent: Boolean
    suspend fun await(): Consent
    fun deliver(consent: Consent)
    fun clear()
}

/** 启动采集的入口策略由 flavor 提供，app 的 main 代码不出现任何 flavor 分支。 */
interface AppFlowCoordinator {
    fun startCapture(context: Context)
}

class ConsentDeniedException : IllegalStateException("Screen capture consent was denied")
class CaptureFailedException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)
