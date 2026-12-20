package com.example.batterystats

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var device1Url: EditText
    private lateinit var device1Label: EditText
    private lateinit var device2Url: EditText
    private lateinit var device2Label: EditText
    private lateinit var fontSeek: SeekBar
    private lateinit var spacingSeek: SeekBar
    private lateinit var timerFontSeek: SeekBar
    private lateinit var titleFontSeek: SeekBar
    private lateinit var fontValue: TextView
    private lateinit var spacingValue: TextView
    private lateinit var timerFontValue: TextView
    private lateinit var titleFontValue: TextView
    private lateinit var previewName1: TextView
    private lateinit var previewSep1: TextView
    private lateinit var previewValue1: TextView
    private lateinit var previewName2: TextView
    private lateinit var previewSep2: TextView
    private lateinit var previewValue2: TextView
    private lateinit var previewTitle: TextView
    private lateinit var previewTimer: TextView
    private lateinit var previewRow2: LinearLayout
    private lateinit var testBtn: Button
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = WidgetPrefs(this)

        device1Url = findViewById(R.id.device1Url)
        device1Label = findViewById(R.id.device1Label)
        device2Url = findViewById(R.id.device2Url)
        device2Label = findViewById(R.id.device2Label)
        fontSeek = findViewById(R.id.fontSeek)
        spacingSeek = findViewById(R.id.spacingSeek)
        timerFontSeek = findViewById(R.id.timerFontSeek)
        titleFontSeek = findViewById(R.id.titleFontSeek)
        fontValue = findViewById(R.id.fontValue)
        spacingValue = findViewById(R.id.spacingValue)
        timerFontValue = findViewById(R.id.timerFontValue)
        titleFontValue = findViewById(R.id.titleFontValue)
        previewName1 = findViewById(R.id.previewName1)
        previewSep1 = findViewById(R.id.previewSep1)
        previewValue1 = findViewById(R.id.previewValue1)
        previewName2 = findViewById(R.id.previewName2)
        previewSep2 = findViewById(R.id.previewSep2)
        previewValue2 = findViewById(R.id.previewValue2)
        previewTitle = findViewById(R.id.previewTitle)
        previewTimer = findViewById(R.id.previewTimer)
        previewRow2 = findViewById(R.id.previewRow2)
        testBtn = findViewById(R.id.testBtn)
        status = findViewById(R.id.status)

        // 填回已有设置
        device1Url.setText(prefs.device1Url)
        device1Label.setText(prefs.device1Label)
        device2Url.setText(prefs.device2Url)
        device2Label.setText(prefs.device2Label)

        fontSeek.max = WidgetPrefs.MAX_FONT_SP - WidgetPrefs.MIN_FONT_SP
        fontSeek.progress = prefs.fontSizeSp - WidgetPrefs.MIN_FONT_SP
        spacingSeek.max = WidgetPrefs.MAX_LINE_SPACING_DP
        spacingSeek.progress = prefs.lineSpacingDp
        timerFontSeek.max = WidgetPrefs.MAX_TIMER_FONT_SP - WidgetPrefs.MIN_TIMER_FONT_SP
        timerFontSeek.progress = prefs.timerFontSizeSp - WidgetPrefs.MIN_TIMER_FONT_SP
        titleFontSeek.max = WidgetPrefs.MAX_TITLE_FONT_SP - WidgetPrefs.MIN_TITLE_FONT_SP
        titleFontSeek.progress = prefs.titleFontSizeSp - WidgetPrefs.MIN_TITLE_FONT_SP

        val seekListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updatePreview()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        }
        fontSeek.setOnSeekBarChangeListener(seekListener)
        spacingSeek.setOnSeekBarChangeListener(seekListener)
        timerFontSeek.setOnSeekBarChangeListener(seekListener)
        titleFontSeek.setOnSeekBarChangeListener(seekListener)

        val labelWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updatePreview()
        }
        device1Label.addTextChangedListener(labelWatcher)
        device2Label.addTextChangedListener(labelWatcher)

        findViewById<Button>(R.id.saveBtn).setOnClickListener { saveSettings() }
        testBtn.setOnClickListener { testConnection() }

        updatePreview()

        // 打开设置页时顺手刷新一次小部件数据
        WidgetUpdater.requestRefresh(this)
    }

    private fun updatePreview() {
        val fontSp = WidgetPrefs.MIN_FONT_SP + fontSeek.progress
        val spacingDp = spacingSeek.progress
        val timerSp = WidgetPrefs.MIN_TIMER_FONT_SP + timerFontSeek.progress
        val titleSp = WidgetPrefs.MIN_TITLE_FONT_SP + titleFontSeek.progress

        fontValue.text = "$fontSp sp"
        spacingValue.text = "$spacingDp dp"
        timerFontValue.text = "$timerSp sp"
        titleFontValue.text = "$titleSp sp"

        val gapPx = dp(spacingDp.toFloat())
        previewRow2.setPadding(0, gapPx, 0, 0)

        previewName1.text = device1Label.text.toString().trim()
            .ifBlank { WidgetPrefs.DEFAULT_DEVICE1_LABEL }
        previewName2.text = device2Label.text.toString().trim()
            .ifBlank { WidgetPrefs.DEFAULT_DEVICE2_LABEL }

        val font = fontSp.toFloat()
        for (view in listOf(
            previewName1, previewSep1, previewValue1,
            previewName2, previewSep2, previewValue2
        )) {
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, font)
        }
        previewTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, timerSp.toFloat())
        previewTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, titleSp.toFloat())
    }

    private fun saveSettings() {
        val prefs = WidgetPrefs(this)
        // 留空使用默认地址；填写后自动规范成 http://IP:端口
        val rawUrl1 = device1Url.text.toString()
        val rawUrl2 = device2Url.text.toString()
        prefs.device1Url = if (rawUrl1.isBlank()) {
            WidgetPrefs.DEFAULT_DEVICE1_URL
        } else {
            ServerClient.normalizeUrl(rawUrl1)
        }
        prefs.device2Url = if (rawUrl2.isBlank()) {
            WidgetPrefs.DEFAULT_DEVICE2_URL
        } else {
            ServerClient.normalizeUrl(rawUrl2)
        }
        prefs.device1Label = device1Label.text.toString().trim()
            .ifBlank { WidgetPrefs.DEFAULT_DEVICE1_LABEL }
        prefs.device2Label = device2Label.text.toString().trim()
            .ifBlank { WidgetPrefs.DEFAULT_DEVICE2_LABEL }
        prefs.fontSizeSp = WidgetPrefs.MIN_FONT_SP + fontSeek.progress
        prefs.lineSpacingDp = spacingSeek.progress
        prefs.timerFontSizeSp = WidgetPrefs.MIN_TIMER_FONT_SP + timerFontSeek.progress
        prefs.titleFontSizeSp = WidgetPrefs.MIN_TITLE_FONT_SP + titleFontSeek.progress

        device1Url.setText(prefs.device1Url)
        device2Url.setText(prefs.device2Url)
        updatePreview()

        // 先按新设置重画，再触发一次联网刷新
        WidgetUpdater.renderCached(this)
        WidgetUpdater.scheduleNext(this)
        WidgetUpdater.requestRefresh(this)

        status.text = if (WidgetUpdater.hasWidgets(this)) {
            "已保存，小部件正在刷新…"
        } else {
            "已保存。请回到桌面添加“电量小部件”。"
        }
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
    }

    private fun testConnection() {
        val url1 = ServerClient.normalizeUrl(device1Url.text.toString())
        val url2 = ServerClient.normalizeUrl(device2Url.text.toString())
        if (url1.isBlank() && url2.isBlank()) {
            status.text = "请先填写至少一台手机的地址"
            return
        }

        testBtn.isEnabled = false
        status.text = "正在连接…"

        val name1 = device1Label.text.toString().trim().ifBlank { WidgetPrefs.DEFAULT_DEVICE1_LABEL }
        val name2 = device2Label.text.toString().trim().ifBlank { WidgetPrefs.DEFAULT_DEVICE2_LABEL }
        val targets = listOf(
            name1 to url1,
            name2 to url2
        )

        Thread {
            val parts = mutableListOf<String>()
            for ((name, url) in targets) {
                if (url.isBlank()) continue
                try {
                    val row = ServerClient.fetchDevices(url).rows.firstOrNull()
                    val value = when {
                        row == null -> "无数据"
                        !row.online -> "离线"
                        row.battery != null -> "${row.battery}%"
                        else -> "电量未知"
                    }
                    parts.add("$name $value")
                } catch (e: Exception) {
                    parts.add("$name 连接失败(${e.message ?: e.javaClass.simpleName})")
                }
            }
            ui {
                status.text = "连接结果：" + parts.joinToString("，")
                testBtn.isEnabled = true
            }
        }.start()
    }

    private fun ui(block: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) block()
        }
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
}
