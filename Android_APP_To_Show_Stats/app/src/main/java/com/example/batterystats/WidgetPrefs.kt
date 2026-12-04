package com.example.batterystats

import android.content.Context
import android.content.SharedPreferences

data class DeviceSpec(val label: String, val match: String) {
    fun keywords(): List<String> = match
        .split(',', '，', ';', '；')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}

/** 小部件的全部本地设置 + 最近一次从服务器拿到的数据。 */
class WidgetPrefs(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 用户没有填写时，自动使用默认地址。 */
    var serverUrl: String
        get() = prefs.getString(KEY_SERVER, "")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_SERVER_URL
        set(value) = prefs.edit().putString(KEY_SERVER, value.trim()).apply()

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

    var device1Match: String
        get() = prefs.getString(KEY_DEVICE1_MATCH, DEFAULT_DEVICE1_MATCH).orEmpty()
        set(value) = prefs.edit().putString(KEY_DEVICE1_MATCH, value.trim()).apply()

    var device2Label: String
        get() = prefs.getString(KEY_DEVICE2_LABEL, DEFAULT_DEVICE2_LABEL).orEmpty()
        set(value) = prefs.edit().putString(KEY_DEVICE2_LABEL, value.trim()).apply()

    var device2Match: String
        get() = prefs.getString(KEY_DEVICE2_MATCH, DEFAULT_DEVICE2_MATCH).orEmpty()
        set(value) = prefs.edit().putString(KEY_DEVICE2_MATCH, value.trim()).apply()

    val device1: DeviceSpec
        get() = DeviceSpec(
            device1Label.ifBlank { DEFAULT_DEVICE1_LABEL },
            device1Match.ifBlank { DEFAULT_DEVICE1_MATCH }
        )

    val device2: DeviceSpec
        get() = DeviceSpec(
            device2Label.ifBlank { DEFAULT_DEVICE2_LABEL },
            device2Match.ifBlank { DEFAULT_DEVICE2_MATCH }
        )

    /** 服务器 /devices 的原始 JSON，缓存下来供小部件离线时显示。 */
    val lastDevicesJson: String?
        get() = prefs.getString(KEY_LAST_DEVICES, null)

    val lastUpdateMs: Long
        get() = prefs.getLong(KEY_LAST_UPDATE, 0L)

    val lastError: String?
        get() = prefs.getString(KEY_LAST_ERROR, null)

    fun saveFetchSuccess(rawJson: String, atMs: Long) {
        prefs.edit()
            .putString(KEY_LAST_DEVICES, rawJson)
            .putLong(KEY_LAST_UPDATE, atMs)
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

        /** 默认服务器：运行 Server/app.py 的电脑（当前为该电脑的局域网 IP）。 */
        const val DEFAULT_SERVER_URL = "http://192.168.2.56:5010"

        const val DEFAULT_DEVICE1_LABEL = "三"
        const val DEFAULT_DEVICE1_MATCH = "三折叠,mate xt,matext,trifold"

        const val DEFAULT_DEVICE2_LABEL = "s22u"
        const val DEFAULT_DEVICE2_MATCH = "s22u,s22 ultra,s22ultra,sm-s908"

        private const val PREFS_NAME = "battery_widget_settings"

        private const val KEY_SERVER = "server_url"
        private const val KEY_FONT_SIZE = "font_size_sp"
        private const val KEY_LINE_SPACING = "line_spacing_dp"
        private const val KEY_TIMER_FONT_SIZE = "timer_font_size_sp"
        private const val KEY_TITLE_FONT_SIZE = "title_font_size_sp"
        private const val KEY_DEVICE1_LABEL = "device1_label"
        private const val KEY_DEVICE1_MATCH = "device1_match"
        private const val KEY_DEVICE2_LABEL = "device2_label"
        private const val KEY_DEVICE2_MATCH = "device2_match"
        private const val KEY_LAST_DEVICES = "last_devices_json"
        private const val KEY_LAST_UPDATE = "last_update_ms"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
