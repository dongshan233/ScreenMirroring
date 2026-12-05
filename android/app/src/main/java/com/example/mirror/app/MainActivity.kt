package com.example.mirror.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.example.mirror.core.api.AppFlowCoordinator
import org.koin.android.ext.android.inject

/** 只负责触发启动，具体走不走授权页由 flavor 的 AppFlowCoordinator 决定。 */
class MainActivity : AppCompatActivity() {
    private val coordinator: AppFlowCoordinator by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        val start = Button(this).apply {
            text = "开始投屏"
            setOnClickListener { coordinator.startCapture(this@MainActivity) }
        }
        root.addView(
            start,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        setContentView(root)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }
}
