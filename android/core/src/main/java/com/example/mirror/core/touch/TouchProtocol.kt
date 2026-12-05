package com.example.mirror.core.touch

import android.view.MotionEvent
import java.nio.ByteBuffer

data class TouchEvent(
    val action: Int,
    val pointerId: Int,
    val x: Float,
    val y: Float,
    val pressure: Float,
    val eventTime: Long,
)

/** 触控事件走 TCP 38522 控制帧；DOWN/UP 顺序不可乱、不可丢（§6.2）。 */
object TouchProtocol {
    const val SIZE = 28

    fun encode(e: TouchEvent): ByteArray = ByteBuffer.allocate(SIZE).apply {
        putInt(e.action)
        putInt(e.pointerId)
        putFloat(e.x)
        putFloat(e.y)
        putFloat(e.pressure)
        putLong(e.eventTime)
    }.array()

    fun decode(b: ByteArray): TouchEvent? {
        if (b.size < SIZE) return null
        val buf = ByteBuffer.wrap(b)
        return TouchEvent(
            action = buf.int,
            pointerId = buf.int,
            x = buf.float,
            y = buf.float,
            pressure = buf.float,
            eventTime = buf.long,
        )
    }

    /** 断连 / 超时 / 新 DOWN 前补 CANCEL，清掉副屏残留 pressed 状态（§10.3）。 */
    fun cancelEvent(): TouchEvent =
        TouchEvent(MotionEvent.ACTION_CANCEL, 0, 0f, 0f, 0f, 0L)
}
