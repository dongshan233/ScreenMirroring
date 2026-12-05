package com.example.mirror.receiver

import com.example.mirror.core.codec.CodecConfig

/** 接收端配置。真实部署应通过二维码 / 配置注入发送端地址，禁止硬编码（§6.1）。 */
object ReceiverConfig {
    /** G4 固定 IP 联调时改成发送端 IP，用于 TCP 38522 回传触控与 KEYFRAME_REQ。 */
    const val SENDER_HOST = "192.168.1.101"
    val codec = CodecConfig()
}
