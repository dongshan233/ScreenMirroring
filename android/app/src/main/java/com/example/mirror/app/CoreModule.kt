package com.example.mirror.app

import android.content.Context
import com.example.mirror.core.api.CaptureRequest
import com.example.mirror.core.codec.CodecConfig
import com.example.mirror.core.codec.EncodedFrameSink
import com.example.mirror.core.codec.EncodedFrameSinkDelegate
import com.example.mirror.core.codec.MirrorEncoder
import com.example.mirror.core.rtp.RtpPacketizer
import com.example.mirror.core.rtp.UdpSender
import org.koin.dsl.module
import java.io.File
import java.net.InetAddress

/**
 * 与 flavor 无关的部件装配。采集层（ScreenSource / ConsentRepository）与
 * 启动策略（AppFlowCoordinator）都在 flavorModule 里，本文件不出现任何 if(flavor)。
 */
val coreModule = module {
    single<CodecConfig> { AppConfig.codec }
    single<CaptureRequest> { AppConfig.request }

    single { EncodedFrameSinkDelegate() }
    // MirrorEncoder 构造参数是 EncodedFrameSink 接口，必须显式按接口暴露同一实例，
    // 否则 Koin 只能按 EncodedFrameSinkDelegate 具体类型解析，运行时报 NoBeanDefFoundException。
    single<EncodedFrameSink> { get<EncodedFrameSinkDelegate>() }
    single { MirrorEncoder(get(), dumpFileOrNull(get())) }
    single { RtpPacketizer(get<CodecConfig>().mtu, get<CodecConfig>().rtpClockHz) }
    single { UdpSender(InetAddress.getByName(AppConfig.REMOTE_HOST), get<CodecConfig>().rtpPort) }
    single { MirrorPipeline(get(), get(), get(), get()) }
}

private fun dumpFileOrNull(context: Context): File? =
    if (AppConfig.codec.dumpH264) File(context.getExternalFilesDir(null), "mirror.h264") else null
