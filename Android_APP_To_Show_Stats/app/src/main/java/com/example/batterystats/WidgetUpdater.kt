package com.example.batterystats

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.example.batterystats.ServerClient.Row

/** 负责拉取数据、拼装 RemoteViews、定时刷新。 */
object WidgetUpdater {

    const val ACTION_REFRESH = "com.example.batterystats.action.REFRESH"

    /** 自动刷新间隔固定为 1 分钟。 */
    private const val REFRESH_INTERVAL_MS = 60_000L

    /** 1×1 时的基准尺寸（dp），缩放比例以它为 1.0。 */
    private const val REFERENCE_WIDTH_DP = 72f
    private const val REFERENCE_HEIGHT_DP = 64f
    private const val MIN_SCALE = 0.6f
    private const val MAX_SCALE = 4f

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
        val targets = listOf(
            1 to prefs.device1.url,
            2 to prefs.device2.url
        )
        var raw1: String? = null
        var raw2: String? = null
        var successCount = 0
        var firstError: String? = null

        for ((slot, url) in targets) {
            if (url.isBlank()) continue
            try {
                val result = ServerClient.fetchDevices(url)
                if (slot == 1) raw1 = result.rawJson else raw2 = result.rawJson
                successCount++
            } catch (e: Exception) {
                if (firstError == null) firstError = e.message ?: e.javaClass.simpleName
            }
        }

        if (successCount > 0) {
            prefs.saveFetchSuccess(raw1, raw2, System.currentTimeMillis())
        } else {
            prefs.saveFetchError(firstError ?: "请先打开 App 设置手机地址")
        }
        renderCached(context)
    }

    /** 用本地缓存刷新小部件（设置变化、刚添加时也能立刻显示）。 */
    fun renderCached(context: Context) {
        val ids = widgetIds(context)
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        for (id in ids) {
            manager.updateAppWidget(id, buildViews(context, id))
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

    private fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
        val prefs = WidgetPrefs(context)
        val first = ServerClient.parseRows(prefs.lastDevice1Json).firstOrNull()
        val second = ServerClient.parseRows(prefs.lastDevice2Json).firstOrNull()

        // 1×1 基准尺寸；小部件被拉大/压小时按比例缩放所有文字和内边距。
        val scale = widgetScale(context, appWidgetId)

        val views = RemoteViews(context.packageName, R.layout.widget_battery)

        views.setTextViewText(R.id.device1_name, nameText(prefs.device1.label))
        views.setTextViewText(R.id.device1_value, valueText(first))
        views.setTextColor(R.id.device1_value, valueColor(context, first))

        views.setTextViewText(R.id.device2_name, nameText(prefs.device2.label))
        views.setTextViewText(R.id.device2_value, valueText(second))
        views.setTextColor(R.id.device2_value, valueColor(context, second))

        // 底色内边距跟着尺寸缩放
        val density = context.resources.displayMetrics.density
        val padPx = (4f * density * scale).toInt()
        views.setViewPadding(R.id.widget_root, padPx, padPx, padPx, padPx)

        // 字体大小
        val fontSp = prefs.fontSizeSp * scale
        for (id in intArrayOf(
            R.id.device1_name, R.id.device1_sep, R.id.device1_value,
            R.id.device2_name, R.id.device2_sep, R.id.device2_value
        )) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, fontSp)
        }

        // 行间距：用第二行的上内边距实现，RemoteViews 支持 setViewPadding。
        val gapPx = (prefs.lineSpacingDp * density * scale).toInt()
        views.setViewPadding(R.id.row2, 0, gapPx, 0, 0)

        // 顶部标题：字号单独设置，并按字号给顶部留出空间，避免大字压到电量行。
        val titleSp = prefs.titleFontSizeSp * scale
        views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, titleSp)
        val titleSpacePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            titleSp + 2f,   // 文字高度 + 一点间隙
            context.resources.displayMetrics
        ).toInt()

        // 底部计时：字号单独设置，并按字号给底部留出空间，避免大字压到电量行。
        val timerSp = prefs.timerFontSizeSp * scale
        views.setTextViewTextSize(R.id.refresh_timer, TypedValue.COMPLEX_UNIT_SP, timerSp)
        val timerSpacePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            timerSp + 2f,   // 文字高度 + 一点间隙
            context.resources.displayMetrics
        ).toInt()
        // setViewPadding 会覆盖 XML 里的四个方向内边距，所以标题预留的顶部空间
        // 也要在这里一起设置。
        views.setViewPadding(R.id.rows, 0, titleSpacePx, 0, timerSpacePx)

        // 距上次成功刷新过了多久（00:00 起）。Chronometer 在桌面进程里
        // 自己每秒走字，所以这里只给一个基准时间，不需要为了秒针频繁唤醒。
        // 用「当前墙钟 - 上次刷新时刻」倒推出基准的 elapsedRealtime，
        // 这样即使中间重启过手机，显示的时长也依然正确。
        val sinceMs = if (prefs.lastUpdateMs > 0L) {
            (System.currentTimeMillis() - prefs.lastUpdateMs).coerceAtLeast(0L)
        } else {
            0L
        }
        views.setChronometer(
            R.id.refresh_timer,
            SystemClock.elapsedRealtime() - sinceMs,
            null,
            true
        )

        attachClicks(context, views)
        return views
    }

    /**
     * 根据小部件当前占用的尺寸算出缩放比例。
     * 选项里的宽高单位是 dp；竖屏用 minWidth × maxHeight，横屏用 maxWidth × minHeight。
     */
    private fun widgetScale(context: Context, appWidgetId: Int): Float {
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)

        val portrait = context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val widthDp = if (portrait) minW else maxW
        val heightDp = if (portrait) maxH else minH
        if (widthDp <= 0 || heightDp <= 0) return 1f

        val widthScale = widthDp / REFERENCE_WIDTH_DP
        val heightScale = heightDp / REFERENCE_HEIGHT_DP
        return minOf(widthScale, heightScale).coerceIn(MIN_SCALE, MAX_SCALE)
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

    private fun nameText(label: String): String = label.ifBlank { "设备" }

    private fun valueText(row: Row?): String = when {
        row == null -> "—"
        !row.online -> "离线"
        row.battery == null -> "--"
        // 充电中：百分比后面加一个闪电 emoji（️ 保证按彩色 emoji 渲染）
        row.charging -> "${row.battery}⚡️"
        else -> row.battery.toString()
    }

    private fun valueColor(context: Context, row: Row?): Int =
        if (row?.online == true && row.battery != null) {
            ContextCompat.getColor(context, R.color.widget_value)
        } else {
            OFFLINE_VALUE_COLOR
        }
}
