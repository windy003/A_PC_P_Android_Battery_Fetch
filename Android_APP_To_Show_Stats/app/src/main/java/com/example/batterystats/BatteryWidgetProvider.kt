package com.example.batterystats

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

class BatteryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        // 先用缓存立刻画出内容，再发广播去服务器拿最新数据
        WidgetUpdater.renderCached(context)
        WidgetUpdater.scheduleNext(context)
        WidgetUpdater.requestRefresh(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        // 用户拖动边缘调整大小后，按新尺寸重新缩放内容
        WidgetUpdater.renderCached(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetUpdater.scheduleNext(context)
        WidgetUpdater.requestRefresh(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetUpdater.cancelSchedule(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)

        when (intent.action) {
            WidgetUpdater.ACTION_REFRESH,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                WidgetUpdater.scheduleNext(context)
                if (!WidgetUpdater.hasWidgets(context)) return

                // goAsync 给广播接收器争取后台完成网络请求的时间
                val pendingResult = goAsync()
                Thread {
                    try {
                        WidgetUpdater.fetchAndRender(context)
                    } finally {
                        WidgetUpdater.scheduleNext(context)
                        pendingResult.finish()
                    }
                }.start()
            }
        }
    }
}
