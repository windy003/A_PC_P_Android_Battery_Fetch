package com.example.batterymonitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * 开机 / 应用更新后自动拉起电量服务。
 * Android 12+ 允许从 BOOT_COMPLETED 启动前台服务,不受后台启动限制。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val prefs = context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
                // 用户在界面上点过“停止”就不再自动拉起
                if (!prefs.getBoolean("autoStart", true)) return
                ContextCompat.startForegroundService(
                    context, Intent(context, BatteryHttpService::class.java))
            }
        }
    }
}
