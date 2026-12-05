package com.example.mirror.app

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.example.mirror.core.api.Consent
import com.example.mirror.core.api.ConsentRepository
import org.koin.android.ext.android.inject

/**
 * normal flavor 专属。生命周期极短：弹系统授权框 → 拿到结果 → deliver → 启动 Service → finish。
 * registerForActivityResult 作为属性在 Activity 创建时注册，满足 STARTED 之前注册的要求。
 */
class ConsentActivity : ComponentActivity() {
    private val repo: ConsentRepository by inject()

    private val launcher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val consent = if (result.resultCode == RESULT_OK && result.data != null) {
            Consent.Granted(result.resultCode, result.data!!)
        } else {
            Consent.Denied
        }
        // 清掉历史授权结果：重复点击时不能让 Service 拿到已用过的旧 token（API 34+ 一次有效）
        repo.clear()
        repo.deliver(consent)
        if (consent is Consent.Granted) {
            startForegroundService(Intent(this, MirrorService::class.java))
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        // API 34+：每次会话都要重新走 createScreenCaptureIntent()，不能复用上次 token
        launcher.launch(mpm.createScreenCaptureIntent())
    }
}
