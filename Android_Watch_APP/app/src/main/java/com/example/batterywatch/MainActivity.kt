package com.example.batterywatch

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

/** 手表上的小设置页：填两台手机的地址，不会自动刷新小部件。 */
class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = WatchPrefs(this)
        val device1Url = findViewById<EditText>(R.id.device1Url)
        val device2Url = findViewById<EditText>(R.id.device2Url)
        val status = findViewById<TextView>(R.id.status)

        device1Url.setText(prefs.device1Url)
        device2Url.setText(prefs.device2Url)

        findViewById<Button>(R.id.saveBtn).setOnClickListener {
            val raw1 = device1Url.text.toString()
            val raw2 = device2Url.text.toString()
            prefs.device1Url = if (raw1.isBlank()) {
                WatchPrefs.DEFAULT_DEVICE1_URL
            } else {
                ServerClient.normalizeUrl(raw1)
            }
            prefs.device2Url = if (raw2.isBlank()) {
                WatchPrefs.DEFAULT_DEVICE2_URL
            } else {
                ServerClient.normalizeUrl(raw2)
            }
            device1Url.setText(prefs.device1Url)
            device2Url.setText(prefs.device2Url)
            status.text = "已保存。手表左滑到小部件，点“获取”刷新。"
        }

        findViewById<Button>(R.id.testBtn).setOnClickListener {
            val url1 = ServerClient.normalizeUrl(device1Url.text.toString())
            val url2 = ServerClient.normalizeUrl(device2Url.text.toString())
            if (url1.isBlank() && url2.isBlank()) {
                status.text = "请先填写至少一台手机的地址"
                return@setOnClickListener
            }
            status.text = "正在连接…"

            Thread {
                val parts = mutableListOf<String>()
                for ((name, url) in listOf("手机1" to url1, "手机2" to url2)) {
                    if (url.isBlank()) continue
                    try {
                        val row = ServerClient.parseRows(
                            ServerClient.fetchDevices(url).rawJson
                        ).firstOrNull()
                        val value = when {
                            row == null -> "无数据"
                            !row.online -> "离线"
                            row.battery != null -> row.battery.toString()
                            else -> "未知"
                        }
                        parts.add("$name $value")
                    } catch (e: Exception) {
                        parts.add("$name 失败(${e.message ?: e.javaClass.simpleName})")
                    }
                }
                ui { status.text = "连接结果：" + parts.joinToString("，") }
            }.start()
        }
    }

    private fun ui(block: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) block()
        }
    }
}
