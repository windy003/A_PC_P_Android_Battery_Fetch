package com.example.batterystats

import android.content.Context
import android.content.SharedPreferences

/** 每个位置对应一台手机：“电量监控”App 给出的 API 地址 + 显示名称。 */
data class DeviceSpec(val label: String, val url: String)

/** 小部件的全部本地设置 + 最近一次从各台手机拿到的数据。 */
class WidgetPrefs(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 手机 1 的地址，没设置过时使用默认地址（三折叠 192.168.2.94:8080）。 */
    var device1Url: String
        get() = prefs.getString(KEY_DEVICE1_URL, "").orEmpty().trim()
            .ifEmpty { DEFAULT_DEVICE1_URL }
        set(value) {
            val v = value.trim()
            val editor = prefs.edit().putString(KEY_DEVICE1_URL, v)
            if (v.isEmpty()) editor.remove(KEY_LAST_DEVICE1)
            editor.apply()
        }

    /** 手机 2 的地址，没设置过时使用默认地址（s22u 192.168.2.135:8080）。 */
    var device2Url: String
        get() = prefs.getString(KEY_DEVICE2_URL, "").orEmpty().trim()
            .ifEmpty { DEFAULT_DEVICE2_URL }
        set(value) {
            val v = value.trim()
            val editor = prefs.edit().putString(KEY_DEVICE2_URL, v)
            if (v.isEmpty()) editor.remove(KEY_LAST_DEVICE2)
            editor.apply()
        }

    var fontSizeSp: Int
        get() = prefs.getInt(KEY_FONT_SIZE, DEFAULT_FONT_SP).coerceIn(MIN_FONT_SP, MAX_FONT_SP)
        set(value) = prefs.edit()
            .putInt(KEY_FONT_SIZE, value.coerceIn(MIN_FONT_SP, MAX_FONT_SP))
            .apply()

    /** 两行电量之间的额外行间距，单位 dp。 */
    var lineSpacingDp: Int
        get() = prefs.getInt(KEY_LINE_SPACING, DEFAULT_LINE_SPACING_DP)
            .coerceIn(0, MAX_LINE_SPACING_DP)
        set(value) = prefs.edit()
            .putInt(KEY_LINE_SPACING, value.coerceIn(0, MAX_LINE_SPACING_DP))
            .apply()

    /** 底部计时文字的字体大小，和电量字体分开设置。 */
    var timerFontSizeSp: Int
        get() = prefs.getInt(KEY_TIMER_FONT_SIZE, DEFAULT_TIMER_FONT_SP)
            .coerceIn(MIN_TIMER_FONT_SP, MAX_TIMER_FONT_SP)
        set(value) = prefs.edit()
            .putInt(KEY_TIMER_FONT_SIZE, value.coerceIn(MIN_TIMER_FONT_SP, MAX_TIMER_FONT_SP))
            .apply()

    /** 顶部标题“电量信息”的字体大小，和电量字体分开设置。 */
    var titleFontSizeSp: Int
        get() = prefs.getInt(KEY_TITLE_FONT_SIZE, DEFAULT_TITLE_FONT_SP)
            .coerceIn(MIN_TITLE_FONT_SP, MAX_TITLE_FONT_SP)
        set(value) = prefs.edit()
            .putInt(KEY_TITLE_FONT_SIZE, value.coerceIn(MIN_TITLE_FONT_SP, MAX_TITLE_FONT_SP))
            .apply()

    var device1Label: String
        get() = prefs.getString(KEY_DEVICE1_LABEL, DEFAULT_DEVICE1_LABEL).orEmpty()
        set(value) = prefs.edit().putString(KEY_DEVICE1_LABEL, value.trim()).apply()

    var device2Label: String
        get() = prefs.getString(KEY_DEVICE2_LABEL, DEFAULT_DEVICE2_LABEL).orEmpty()
        set(value) = prefs.edit().putString(KEY_DEVICE2_LABEL, value.trim()).apply()

    val device1: DeviceSpec
        get() = DeviceSpec(device1Label.ifBlank { DEFAULT_DEVICE1_LABEL }, device1Url)

    val device2: DeviceSpec
        get() = DeviceSpec(device2Label.ifBlank { DEFAULT_DEVICE2_LABEL }, device2Url)

    /** 手机 1 最近一次返回的原始 JSON，缓存下来供小部件离线时显示。 */
    val lastDevice1Json: String?
        get() = prefs.getString(KEY_LAST_DEVICE1, null)

    /** 手机 2 最近一次返回的原始 JSON。 */
    val lastDevice2Json: String?
        get() = prefs.getString(KEY_LAST_DEVICE2, null)

    val lastUpdateMs: Long
        get() = prefs.getLong(KEY_LAST_UPDATE, 0L)

    val lastError: String?
        get() = prefs.getString(KEY_LAST_ERROR, null)

    /** 只更新本次成功拿到的那些手机，失败的那台保留上次的缓存。 */
    fun saveFetchSuccess(raw1: String?, raw2: String?, atMs: Long) {
        val editor = prefs.edit()
        if (raw1 != null) editor.putString(KEY_LAST_DEVICE1, raw1)
        if (raw2 != null) editor.putString(KEY_LAST_DEVICE2, raw2)
        editor.putLong(KEY_LAST_UPDATE, atMs)
            .remove(KEY_LAST_ERROR)
            .apply()
    }

    fun saveFetchError(message: String) {
        prefs.edit().putString(KEY_LAST_ERROR, message).apply()
    }

    companion object {
        const val MIN_FONT_SP = 8
        const val MAX_FONT_SP = 20
        const val DEFAULT_FONT_SP = 11

        const val MAX_LINE_SPACING_DP = 12
        const val DEFAULT_LINE_SPACING_DP = 1

        const val MIN_TIMER_FONT_SP = 6
        const val MAX_TIMER_FONT_SP = 16
        const val DEFAULT_TIMER_FONT_SP = 8

        const val MIN_TITLE_FONT_SP = 6
        const val MAX_TITLE_FONT_SP = 20
        const val DEFAULT_TITLE_FONT_SP = 8

        /** 写死的两台手机地址：.94 = 三，.135 = s22u */
        const val DEFAULT_DEVICE1_URL = "http://192.168.2.94:8080"
        const val DEFAULT_DEVICE2_URL = "http://192.168.2.135:8080"

        const val DEFAULT_DEVICE1_LABEL = "三"
        const val DEFAULT_DEVICE2_LABEL = "s22u"

        private const val PREFS_NAME = "battery_widget_settings"

        private const val KEY_DEVICE1_URL = "device1_url"
        private const val KEY_DEVICE2_URL = "device2_url"
        private const val KEY_FONT_SIZE = "font_size_sp"
        private const val KEY_LINE_SPACING = "line_spacing_dp"
        private const val KEY_TIMER_FONT_SIZE = "timer_font_size_sp"
        private const val KEY_TITLE_FONT_SIZE = "title_font_size_sp"
        private const val KEY_DEVICE1_LABEL = "device1_label"
        private const val KEY_DEVICE2_LABEL = "device2_label"
        private const val KEY_LAST_DEVICE1 = "last_device1_json"
        private const val KEY_LAST_DEVICE2 = "last_device2_json"
        private const val KEY_LAST_UPDATE = "last_update_ms"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
