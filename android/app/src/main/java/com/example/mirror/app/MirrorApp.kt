package com.example.mirror.app

import android.app.Application
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin

/** composition root：coreModule 两种形态共用，flavorModule 由 src/normal 或 src/system 提供。 */
class MirrorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidLogger()
            androidContext(this@MirrorApp)
            modules(coreModule, flavorModule)
        }
    }
}
