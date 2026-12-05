package com.example.mirror.capture.normal

import com.example.mirror.core.api.ConsentRepository
import com.example.mirror.core.api.ScreenSource
import org.koin.dsl.module

/** normal flavor 的采集层装配，由 app/src/normal 的 flavorModule 通过 includes() 引入。 */
val captureNormalModule = module {
    single<ConsentRepository> { InMemoryConsentRepository() }
    single<ScreenSource> { MediaProjectionSource(get(), get()) }
}
