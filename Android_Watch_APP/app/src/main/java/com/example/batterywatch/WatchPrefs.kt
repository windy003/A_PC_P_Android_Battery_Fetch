package com.example.batterywatch

import android.content.Context
import android.content.SharedPreferences

/** 手表端设置与最近一次从各台手机拿到的电量缓存。 */
class WatchPrefs(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 手机 1 的“电量监控”App 地址，没设置过时使用默认地址（三 192.168.2.94:8080）。 */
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

    /** 手机 1 最近一次返回的原始 JSON，小部件进入时直接读它，不发网络请求。 */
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
        /** 写死的两台手机地址：.94 = 三，.135 = s22u */
        const val DEFAULT_DEVICE1_URL = "http://192.168.2.94:8080"
        const val DEFAULT_DEVICE2_URL = "http://192.168.2.135:8080"

        private const val PREFS_NAME = "watch_battery_prefs"
        private const val KEY_DEVICE1_URL = "device1_url"
        private const val KEY_DEVICE2_URL = "device2_url"
        private const val KEY_LAST_DEVICE1 = "last_device1_json"
        private const val KEY_LAST_DEVICE2 = "last_device2_json"
        private const val KEY_LAST_UPDATE = "last_update_ms"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
