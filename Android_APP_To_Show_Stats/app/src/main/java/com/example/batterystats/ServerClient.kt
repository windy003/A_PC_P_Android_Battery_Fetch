package com.example.batterystats

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 访问“电量监控”App 提供的手机端 HTTP API（/battery 或 /devices）。 */
object ServerClient {

    data class Row(
        val deviceId: String,
        val name: String,
        val online: Boolean,
        val battery: Int?,
        val charging: Boolean
    )

    data class FetchResult(val rows: List<Row>, val rawJson: String)

    /** 允许只填 IP、IP:端口 或完整 /battery、/devices 地址，自动补 http:// 并去掉接口后缀。 */
    fun normalizeUrl(raw: String): String {
        var value = raw.trim().trimEnd('/')
        if (value.isEmpty()) return ""
        if (value.endsWith("/devices", ignoreCase = true)) {
            value = value.dropLast("/devices".length).trimEnd('/')
        }
        if (value.endsWith("/battery", ignoreCase = true)) {
            value = value.dropLast("/battery".length).trimEnd('/')
        }
        if (!value.startsWith("http://", ignoreCase = true) &&
            !value.startsWith("https://", ignoreCase = true)
        ) {
            value = "http://$value"
        }
        return value
    }

    /** 先请求手机端的 /battery（单个 JSON 对象），404 时再退回 /devices（对象数组）。 */
    @Throws(IOException::class)
    fun fetchDevices(serverUrl: String): FetchResult {
        val base = normalizeUrl(serverUrl)
        if (base.isEmpty()) throw IOException("请先设置设备地址")

        val first = httpGet("$base/battery")
        if (first.first in 200..299) {
            return FetchResult(parseRows(first.second), first.second)
        }
        if (first.first != 404) {
            throw IOException("HTTP ${first.first} ${first.second.take(100)}".trim())
        }

        val second = httpGet("$base/devices")
        if (second.first !in 200..299) {
            throw IOException("HTTP ${second.first} ${second.second.take(100)}".trim())
        }
        return FetchResult(parseRows(second.second), second.second)
    }

    @Throws(IOException::class)
    private fun httpGet(url: String): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 6000
            requestMethod = "GET"
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return code to body
        } finally {
            conn.disconnect()
        }
    }

    /** 兼容两种返回：手机端 /battery 的单个对象，或 /devices 的对象数组。 */
    fun parseRows(rawJson: String?): List<Row> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            val trimmed = rawJson.trim()
            if (trimmed.startsWith("[")) {
                val array = JSONArray(trimmed)
                buildList {
                    for (index in 0 until array.length()) {
                        val obj = array.optJSONObject(index) ?: continue
                        add(rowFrom(obj))
                    }
                }
            } else {
                listOf(rowFrom(JSONObject(trimmed)))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun rowFrom(obj: JSONObject): Row {
        val deviceId = obj.optString("deviceId", "")
        return Row(
            deviceId = deviceId,
            name = obj.optString("name", deviceId),
            // 手机端 /battery 是实时读电量返回，不带 online 字段时默认在线
            online = obj.optBoolean("online", true),
            battery = (obj.opt("battery") as? Number)?.toInt(),
            charging = obj.optBoolean("charging", false)
        )
    }
}
