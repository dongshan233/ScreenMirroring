package com.example.mirror.app

import android.content.Context
import android.content.Intent
import com.example.mirror.capture.system.captureSystemModule
import com.example.mirror.core.api.AppFlowCoordinator
import org.koin.dsl.module

/** system 变体的 flavorModule，与 normal 变体提供同名符号，app/main 零分支。 */
val flavorModule = module {
    includes(captureSystemModule)
    single<AppFlowCoordinator> { SystemFlowCoordinator() }
}

private class SystemFlowCoordinator : AppFlowCoordinator {
    override fun startCapture(context: Context) {
        // 无授权页，直接启动前台服务
        context.startForegroundService(Intent(context, MirrorService::class.java))
    }
}
