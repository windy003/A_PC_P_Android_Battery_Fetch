package com.example.batterystats

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.example.batterystats.ServerClient.Row

/** 负责拉取数据、拼装 RemoteViews、定时刷新。 */
object WidgetUpdater {

    const val ACTION_REFRESH = "com.example.batterystats.action.REFRESH"

    /** 自动刷新间隔固定为 1 分钟。 */
    private const val REFRESH_INTERVAL_MS = 60_000L

    private const val ALARM_REQUEST_CODE = 501
    private const val OPEN_APP_REQUEST_CODE = 502

    private val OFFLINE_VALUE_COLOR = 0x991F2937.toInt()

    fun widgetIds(context: Context): IntArray {
        val manager = AppWidgetManager.getInstance(context)
        return manager.getAppWidgetIds(ComponentName(context, BatteryWidgetProvider::class.java))
    }

    fun hasWidgets(context: Context): Boolean = widgetIds(context).isNotEmpty()

    /** 让小部件发一次网络请求。没有小部件时直接忽略。 */
    fun requestRefresh(context: Context) {
        if (!hasWidgets(context)) return
        context.sendBroadcast(
            Intent(context, BatteryWidgetProvider::class.java).setAction(ACTION_REFRESH)
        )
    }

    /** 阻塞式拉取；请在后台线程调用。结束后立即刷新所有小部件。 */
    fun fetchAndRender(context: Context) {
        val prefs = WidgetPrefs(context)
        if (prefs.serverUrl.isBlank()) {
            prefs.saveFetchError("请先打开 App 设置服务器地址")
            renderCached(context)
            return
        }

        try {
            val result = ServerClient.fetchDevices(prefs.serverUrl)
            prefs.saveFetchSuccess(result.rawJson, System.currentTimeMillis())
        } catch (e: Exception) {
            prefs.saveFetchError(e.message ?: e.javaClass.simpleName)
        }
        renderCached(context)
    }

    /** 用本地缓存刷新小部件（设置变化、刚添加时也能立刻显示）。 */
    fun renderCached(context: Context) {
        val ids = widgetIds(context)
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        val views = buildViews(context)
        for (id in ids) {
            manager.updateAppWidget(id, views)
        }
    }

    /** 安排下一次自动刷新。 */
    fun scheduleNext(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = refreshAlarmIntent(context)
        if (!hasWidgets(context)) {
            alarmManager.cancel(pending)
            return
        }
        val triggerAt = System.currentTimeMillis() + REFRESH_INTERVAL_MS
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
    }

    fun cancelSchedule(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(refreshAlarmIntent(context))
    }

    private fun refreshAlarmIntent(context: Context): PendingIntent {
        val intent = Intent(context, BatteryWidgetProvider::class.java)
            .setAction(ACTION_REFRESH)
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildViews(context: Context): RemoteViews {
        val prefs = WidgetPrefs(context)
        val rows = ServerClient.parseRows(prefs.lastDevicesJson)
        val first = ServerClient.findDevice(rows, prefs.device1)
        val second = ServerClient.findDevice(rows, prefs.device2)

        val views = RemoteViews(context.packageName, R.layout.widget_battery)

        views.setTextViewText(R.id.device1_name, nameText(prefs.device1.label, first))
        views.setTextViewText(R.id.device1_value, valueText(first))
        views.setTextColor(R.id.device1_value, valueColor(context, first))

        views.setTextViewText(R.id.device2_name, nameText(prefs.device2.label, second))
        views.setTextViewText(R.id.device2_value, valueText(second))
        views.setTextColor(R.id.device2_value, valueColor(context, second))

        // 字体大小
        val fontSp = prefs.fontSizeSp.toFloat()
        for (id in intArrayOf(
            R.id.device1_name, R.id.device1_sep, R.id.device1_value,
            R.id.device2_name, R.id.device2_sep, R.id.device2_value
        )) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, fontSp)
        }

        // 行间距：用第二行的上内边距实现，RemoteViews 支持 setViewPadding。
        val density = context.resources.displayMetrics.density
        val gapPx = (prefs.lineSpacingDp * density).toInt()
        views.setViewPadding(R.id.row2, 0, gapPx, 0, 0)

        attachClicks(context, views)
        return views
    }

    private fun attachClicks(context: Context, views: RemoteViews) {
        // 1×1 空间太小，点整个小部件 -> 打开设置页（打开时也会顺带刷新）
        val openIntent = Intent(context, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(
                context,
                OPEN_APP_REQUEST_CODE,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    private fun nameText(label: String, row: Row?): String {
        val name = label.ifBlank { "设备" }
        return if (row?.online == true && row.charging) "$name ⚡" else name
    }

    private fun valueText(row: Row?): String = when {
        row == null -> "—"
        !row.online -> "离线"
        row.battery == null -> "--"
        else -> row.battery.toString()
    }

    private fun valueColor(context: Context, row: Row?): Int =
        if (row?.online == true && row.battery != null) {
            ContextCompat.getColor(context, R.color.widget_value)
        } else {
            OFFLINE_VALUE_COLOR
        }
}
