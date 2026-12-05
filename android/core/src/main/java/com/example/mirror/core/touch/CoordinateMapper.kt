package com.example.mirror.core.touch

import kotlin.math.min

/**
 * 触控坐标映射的单一真源（§10.4）：s / offX / offY / crop 只在这里计算。
 * 接收端 SurfaceView 用 SCALE_ASPECT_FIT，VD 尺寸固定，黑边由 offset 表达。
 */
class CoordinateMapper(
    var cropLeft: Float = 0f,
    var cropTop: Float = 0f,
    var cropRight: Float = 1f,
    var cropBottom: Float = 1f,
) {
    /** @return VD 坐标系内的绝对像素坐标 */
    fun map(x: Float, y: Float, viewW: Int, viewH: Int, vdW: Int, vdH: Int): Pair<Float, Float> {
        if (viewW <= 0 || viewH <= 0 || vdW <= 0 || vdH <= 0) return 0f to 0f
        val s = min(viewW.toFloat() / vdW, viewH.toFloat() / vdH)
        val drawnW = vdW * s
        val drawnH = vdH * s
        val offX = (viewW - drawnW) / 2f
        val offY = (viewH - drawnH) / 2f
        val nx = ((x - offX) / drawnW).coerceIn(0f, 1f)
        val ny = ((y - offY) / drawnH).coerceIn(0f, 1f)
        val cx = cropLeft + nx * (cropRight - cropLeft)
        val cy = cropTop + ny * (cropBottom - cropTop)
        return (cx * vdW) to (cy * vdH)
    }

    /** 由解码输出 MediaFormat 的 KEY_CROP_* 像素值校正，消除 32/64 对齐带来的 padding 行（§8.2）。 */
    fun updateCropFromPixels(left: Int, top: Int, right: Int, bottom: Int, vdW: Int, vdH: Int) {
        if (vdW <= 0 || vdH <= 0) return
        cropLeft = left.toFloat() / vdW
        cropTop = top.toFloat() / vdH
        cropRight = (right + 1).toFloat() / vdW
        cropBottom = (bottom + 1).toFloat() / vdH
    }
}
