package com.example.mirror.app

import android.content.Context
import android.content.Intent
import com.example.mirror.capture.normal.captureNormalModule
import com.example.mirror.core.api.AppFlowCoordinator
import org.koin.dsl.module

/** normal 变体的 flavorModule，与 system 变体提供同名符号，app/main 零分支。 */
val flavorModule = module {
    includes(captureNormalModule)
    single<AppFlowCoordinator> { NormalFlowCoordinator() }
}

private class NormalFlowCoordinator : AppFlowCoordinator {
    override fun startCapture(context: Context) {
        context.startActivity(
            Intent(context, ConsentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
