package com.example.batterymonitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

/**
 * 前台服务:在手机上跑一个极小的 HTTP 服务器,对外提供本机电量的 JSON API。
 *  - GET /battery -> 单个设备 JSON 对象
 *  - GET /devices -> 包成一个数组,兼容小部件/手表等端“填 IP:端口 后拼 /devices”的约定
 * 被查询时才现场读一次电量返回,不再依赖任何服务器。
 */
class BatteryHttpService : Service() {

    private var httpServer: BatteryServer? = null
    private lateinit var prefs: android.content.SharedPreferences

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        startForeground(1, buildNotification("正在提供电量查询服务"))
        httpServer = BatteryServer(LISTEN_PORT).apply {
            start(NanoHTTPD.SOCKET_READ_TIMEOUT, true)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        httpServer?.stop()
        httpServer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 现场读取当前电量,拼成 JSON */
    private fun currentBatteryJson(): JSONObject {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

        // 某些三星机型插电充电时 BatteryManager.isCharging 仍可能返回 false,
        // 因此再用电池广播里的充电状态 / 是否插电兜底检测。
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = bm.isCharging ||
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0

        return JSONObject().apply {
            put("deviceId", deviceId())
            put("name", prefs.getString("name", Build.MODEL))
            put("battery", level)
            put("charging", charging)
            put("plugged", plugged)
            put("online", true)
            put("ip", localIpv4Addresses().firstOrNull() ?: "")
        }
    }

    private fun deviceId(): String {
        var id = prefs.getString("deviceId", null)
        if (id == null) {
            id = UUID.randomUUID().toString()
            prefs.edit().putString("deviceId", id).apply()
        }
        return id
    }

    private fun buildNotification(text: String): Notification {
        val channelId = "battery_service"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId, "电量服务", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(ch)
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("电量监控")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setOngoing(true)
            .build()
    }

    /** 极小 HTTP 服务器: /battery 单设备对象,/devices 单元素数组,/ 同 /battery */
    inner class BatteryServer(port: Int) : NanoHTTPD(port) {
        override fun serve(session: IHTTPSession): Response {
            val path = session.uri.trimEnd('/')
            val battery = currentBatteryJson()
            return when (path) {
                "", "/battery" -> jsonResponse(battery.toString())
                "/devices" -> jsonResponse(JSONArray().put(battery).toString())
                else -> newFixedLengthResponse(
                    Response.Status.NOT_FOUND, "text/plain", "not found")
            }
        }

        private fun jsonResponse(body: String): Response =
            newFixedLengthResponse(Response.Status.OK, "application/json", body).apply {
                addHeader("Cache-Control", "no-store")
                addHeader("Access-Control-Allow-Origin", "*")
            }
    }

    companion object {
        const val LISTEN_PORT = 8080

        /** 本机局域网 IPv4 地址(排除回环),常见的 192.168.x.x 排前面。 */
        fun localIpv4Addresses(): List<String> {
            val addresses = mutableListOf<String>()
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return addresses
                for (iface in interfaces) {
                    if (!iface.isUp || iface.isLoopback) continue
                    for (addr in iface.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            val host = addr.hostAddress ?: continue
                            if (host !in addresses) addresses.add(host)
                        }
                    }
                }
            } catch (_: Exception) {
                // 拿不到 IP 时返回空列表,界面上会提示先连接 WiFi
            }
            return addresses.sortedBy { if (it.startsWith("192.168.")) 0 else 1 }
        }

        /** 其他 App 里可以填写的完整地址列表,例如 http://192.168.2.10:8080/battery */
        fun apiUrls(): List<String> =
            localIpv4Addresses().map { "http://$it:$LISTEN_PORT/battery" }
    }
}
