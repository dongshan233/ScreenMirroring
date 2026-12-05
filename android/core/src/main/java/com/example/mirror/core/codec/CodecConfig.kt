package com.example.mirror.core.codec

/** 原方案 §13 参数与延迟预算的单一真源，避免常量散落在各模块。 */
data class CodecConfig(
    val width: Int = 1600,
    val height: Int = 720,
    val dpi: Int = 320,
    val frameRate: Int = 30,
    val bitrateBps: Int = 5_000_000,
    val iFrameIntervalSec: Int = 2,
    val mtu: Int = 1200,
    val rtpPort: Int = 38521,
    val controlPort: Int = 38522,
    val rtpClockHz: Int = 90_000,
    val jitterBufferFrames: Int = 2,
    val dumpH264: Boolean = false,
)
