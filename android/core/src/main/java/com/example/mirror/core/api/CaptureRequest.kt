package com.example.mirror.core.api

/**
 * 采集模式。MIRROR 对应原方案 §0.3 模式 A（整屏镜像），
 * PRESENTATION 对应模式 B（自家副屏页面，公开 API、无需任何采集权限）。
 */
enum class CaptureMode { MIRROR, PRESENTATION }

/**
 * 上层唯一采集输入。硬约束：width/height 必须与 codec 尺寸完全一致（原方案 §4.2），
 * 旋转由系统等比缩放处理，禁止 resize / 重建 VirtualDisplay。
 */
data class CaptureRequest(
    val width: Int,
    val height: Int,
    val dpi: Int,
    val mode: CaptureMode = CaptureMode.MIRROR,
    val secure: Boolean = false,
)
