package com.example.batterywatch

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

/** 手表上的小设置页：只负责改服务器地址，不会自动刷新小部件。 */
class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = WatchPrefs(this)
        val serverUrl = findViewById<EditText>(R.id.serverUrl)
        val status = findViewById<TextView>(R.id.status)

        serverUrl.setText(prefs.serverUrl)

        findViewById<Button>(R.id.saveBtn).setOnClickListener {
            val raw = serverUrl.text.toString().trim()
            prefs.serverUrl = if (raw.isBlank()) {
                WatchPrefs.DEFAULT_SERVER_URL
            } else {
                ServerClient.normalizeUrl(raw)
            }
            serverUrl.setText(prefs.serverUrl)
            status.text = "已保存。手表左滑到小部件，点“获取”刷新。"
        }

        findViewById<Button>(R.id.testBtn).setOnClickListener {
            val raw = serverUrl.text.toString().trim()
            val url = if (raw.isBlank()) {
                WatchPrefs.DEFAULT_SERVER_URL
            } else {
                ServerClient.normalizeUrl(raw)
            }
            status.text = "正在连接 $url …"

            Thread {
                try {
                    val result = ServerClient.fetchDevices(url)
                    val rows = ServerClient.parseRows(result.rawJson)
                    val summary = if (rows.isEmpty()) {
                        "服务器已响应，但还没有设备注册"
                    } else {
                        rows.joinToString("，") { row ->
                            val value = when {
                                !row.online -> "离线"
                                row.battery != null -> row.battery.toString()
                                else -> "未知"
                            }
                            "${row.name} $value"
                        }
                    }
                    ui { status.text = "连接成功：$summary" }
                } catch (e: Exception) {
                    ui { status.text = "连接失败：${e.message ?: e.javaClass.simpleName}" }
                }
            }.start()
        }
    }

    private fun ui(block: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) block()
        }
    }
}
