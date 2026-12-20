package com.example.batterymonitor

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var apiUrlText: TextView
    private lateinit var copyBtn: Button
    private var currentUrls: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)

        val deviceName = findViewById<EditText>(R.id.deviceName)
        val status = findViewById<TextView>(R.id.status)
        apiUrlText = findViewById(R.id.apiUrl)
        copyBtn = findViewById(R.id.copyBtn)

        deviceName.setText(prefs.getString("name", Build.MODEL))
        copyBtn.setOnClickListener { copyApiUrl() }

        // Android 13+ 需要通知权限,否则前台服务通知不显示
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        // 打开 App 就自动启动服务(除非用户上次点过“停止服务”)
        if (prefs.getBoolean("autoStart", true)) {
            prefs.edit()
                .putString("name", deviceName.text.toString().trim().ifBlank { Build.MODEL })
                .apply()
            ContextCompat.startForegroundService(
                this, Intent(this, BatteryHttpService::class.java))
            status.text = "服务已自动启动,监听端口 ${BatteryHttpService.LISTEN_PORT}"
        }

        findViewById<Button>(R.id.startBtn).setOnClickListener {
            prefs.edit()
                .putString("name", deviceName.text.toString().trim().ifBlank { Build.MODEL })
                .putBoolean("autoStart", true)
                .apply()
            ContextCompat.startForegroundService(
                this, Intent(this, BatteryHttpService::class.java))
            status.text = "服务已启动,监听端口 ${BatteryHttpService.LISTEN_PORT}"
            refreshApiUrls()
            Toast.makeText(this, "电量服务已启动", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.stopBtn).setOnClickListener {
            stopService(Intent(this, BatteryHttpService::class.java))
            prefs.edit().putBoolean("autoStart", false).apply()
            status.text = "服务已停止"
        }
    }

    override fun onResume() {
        super.onResume()
        refreshApiUrls()
    }

    /** 显示给用户看,方便填进小部件 / 手表 / 电脑托盘等其他 App。 */
    private fun refreshApiUrls() {
        currentUrls = BatteryHttpService.apiUrls()
        apiUrlText.text = if (currentUrls.isEmpty()) {
            "未检测到局域网 IP,请先连接 WiFi"
        } else {
            currentUrls.joinToString("\n")
        }
        copyBtn.isEnabled = currentUrls.isNotEmpty()
    }

    /** 一键把地址复制到剪贴板(多个 IP 时复制第一个)。 */
    private fun copyApiUrl() {
        val url = currentUrls.firstOrNull()
        if (url == null) {
            Toast.makeText(this, "未检测到局域网 IP,请先连接 WiFi", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("API 地址", url))
        // Android 13+ 系统自带复制提示,旧系统手动补一个 Toast
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, "已复制: $url", Toast.LENGTH_SHORT).show()
        }
    }
}
