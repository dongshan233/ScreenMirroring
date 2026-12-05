package com.example.mirror.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** system 形态：开机后 10s 内自动恢复投屏（§9.1 / §14.2）。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            context.startForegroundService(Intent(context, MirrorService::class.java))
        }
    }
}
