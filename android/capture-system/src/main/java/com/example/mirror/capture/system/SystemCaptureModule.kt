package com.example.mirror.capture.system

import com.example.mirror.core.api.ConsentRepository
import com.example.mirror.core.api.ScreenSource
import org.koin.dsl.module

/** system flavor 的采集层装配，由 app/src/system 的 flavorModule 通过 includes() 引入。 */
val captureSystemModule = module {
    single<ConsentRepository> { NoOpConsentRepository() }
    single<ScreenSource> { PlatformCaptureSource(get()) }
}
