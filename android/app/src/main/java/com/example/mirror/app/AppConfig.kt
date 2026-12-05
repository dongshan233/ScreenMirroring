package com.example.mirror.app

import com.example.mirror.core.api.CaptureRequest
import com.example.mirror.core.codec.CodecConfig

/** 全局配置单一真源。真实部署时 token 必须由二维码 / 设备配置带外注入（§6.1）。 */
object AppConfig {
    /** G4 第一步固定 IP 时改这里；启用广播发现后由 DiscoveryClient 覆盖。 */
    const val REMOTE_HOST = "192.168.1.100"

    val codec = CodecConfig()
    val request = CaptureRequest(codec.width, codec.height, codec.dpi)

    /** 占位 token，仅用于本地联调，禁止用于任何正式设备。 */
    val token: ByteArray = ByteArray(16) { it.toByte() }
}
