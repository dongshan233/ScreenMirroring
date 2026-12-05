package com.example.mirror.core.touch

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View

/** 发送端注入：必须在主线程、重打时间戳、setSource、用完 recycle（§10.3）。 */
class TouchDispatcher(private val rootView: () -> View?) {
    private val main = Handler(Looper.getMainLooper())

    fun dispatch(e: TouchEvent) {
        main.post {
            val root = rootView() ?: return@post
            val now = SystemClock.uptimeMillis()
            // 12 参数标准重载：
            // (downTime, eventTime, action, x, y, pressure, size, metaState,
            //  xPrecision, yPrecision, deviceId, edgeFlags)
            val me = MotionEvent.obtain(
                now, now, e.action, e.x, e.y, e.pressure,
                1.0f, 0, 1.0f, 1.0f, 0, 0,
            )
            me.source = InputDevice.SOURCE_TOUCHSCREEN
            root.dispatchTouchEvent(me)
            me.recycle()
        }
    }

    fun cancel() = dispatch(TouchProtocol.cancelEvent())
}
