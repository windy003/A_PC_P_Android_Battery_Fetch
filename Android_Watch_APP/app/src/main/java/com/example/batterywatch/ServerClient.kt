package com.example.batterywatch

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 访问 Server/app.py 的 /devices 接口。 */
object ServerClient {

    data class Row(
        val deviceId: String,
        val name: String,
        val online: Boolean,
        val battery: Int?,
        val charging: Boolean
    )

    data class FetchResult(val rawJson: String)

    /** 允许只填 IP 或 IP:端口，自动补 http://，并去掉多余的 / 和 /devices。 */
    fun normalizeUrl(raw: String): String {
        var value = raw.trim().trimEnd('/')
        if (value.isEmpty()) return ""
        if (value.endsWith("/devices", ignoreCase = true)) {
            value = value.dropLast("/devices".length).trimEnd('/')
        }
        if (!value.startsWith("http://", ignoreCase = true) &&
            !value.startsWith("https://", ignoreCase = true)
        ) {
            value = "http://$value"
        }
        return value
    }

    @Throws(IOException::class)
    fun fetchDevices(serverUrl: String): FetchResult {
        val base = normalizeUrl(serverUrl)
        if (base.isEmpty()) throw IOException("请先设置服务器地址")

        val conn = (URL("$base/devices").openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 6000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IOException("HTTP $code ${body.take(100)}".trim())
            }
            return FetchResult(body)
        } finally {
            conn.disconnect()
        }
    }

    fun parseRows(rawJson: String?): List<Row> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(rawJson)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    val deviceId = obj.optString("deviceId", "")
                    add(
                        Row(
                            deviceId = deviceId,
                            name = obj.optString("name", deviceId),
                            online = obj.optBoolean("online", false),
                            battery = (obj.opt("battery") as? Number)?.toInt(),
                            charging = obj.optBoolean("charging", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 关键字依次匹配 name + deviceId，不区分大小写。 */
    fun findDevice(rows: List<Row>, keywords: List<String>): Row? {
        for (keyword in keywords) {
            val needle = keyword.trim().lowercase()
            if (needle.isEmpty()) continue
            rows.firstOrNull { "${it.name} ${it.deviceId}".lowercase().contains(needle) }
                ?.let { return it }
        }
        return null
    }
}
