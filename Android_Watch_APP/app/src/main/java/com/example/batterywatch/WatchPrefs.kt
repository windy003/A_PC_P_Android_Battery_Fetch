package com.example.batterywatch

import android.content.Context
import android.content.SharedPreferences

/** 手表端设置与最近一次电量缓存。 */
class WatchPrefs(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 留空时自动使用默认地址。 */
    var serverUrl: String
        get() = prefs.getString(KEY_SERVER, "")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_SERVER_URL
        set(value) = prefs.edit().putString(KEY_SERVER, value.trim()).apply()

    /** 最近一次 /devices 的原始 JSON，小部件进入时直接读它，不发网络请求。 */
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
        const val DEFAULT_SERVER_URL = "http://192.168.2.56:5010"

        private const val PREFS_NAME = "watch_battery_prefs"
        private const val KEY_SERVER = "server_url"
        private const val KEY_LAST_DEVICES = "last_devices_json"
        private const val KEY_LAST_UPDATE = "last_update_ms"
        private const val KEY_LAST_ERROR = "last_error"
    }
}
