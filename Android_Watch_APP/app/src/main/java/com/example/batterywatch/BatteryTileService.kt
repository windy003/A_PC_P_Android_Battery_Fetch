package com.example.batterywatch

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.concurrent.futures.ResolvableFuture
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.StateBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.TypeBuilders
import androidx.wear.protolayout.expression.DynamicBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 三星手表左滑的“小部件”（Wear OS Tile）。
 *
 * 行为：
 *  - 滑到这个卡片时只读本地缓存，不联网；
 *  - 只有点“获取”按钮（Clickable + LoadAction）才去服务器拉一次；
 *  - 拉完返回新内容，并清空 state 里的 lastClickableId，避免下次进入时重复联网。
 */
class BatteryTileService : TileService() {

    private val executor = Executors.newSingleThreadExecutor()

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest
    ): ListenableFuture<TileBuilders.Tile> {
        val refresh = requestParams.currentState.lastClickableId == CLICK_ID
        return CallbackToFutureAdapter.getFuture<TileBuilders.Tile> { completer ->
            executor.execute {
                try {
                    completer.set(buildTile(refresh))
                } catch (t: Throwable) {
                    completer.setException(t)
                }
            }
            "BatteryTileRequest"
        }
    }

    /**
     * 必须实现资源请求；即使卡片不用图片/字体，也要返回与 resourcesVersion
     * 一致的空白 Resources，否则部分手表会把整个卡片渲染成空白。
     */
    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        ResolvableFuture.create<ResourceBuilders.Resources>().also { future ->
            future.set(
                ResourceBuilders.Resources.Builder()
                    .setVersion(RESOURCES_VERSION)
                    .build()
            )
        }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildTile(refresh: Boolean): TileBuilders.Tile {
        val prefs = WatchPrefs(this)
        if (refresh) {
            var raw1: String? = null
            var raw2: String? = null
            var successCount = 0
            var firstError: String? = null
            for ((slot, url) in listOf(1 to prefs.device1Url, 2 to prefs.device2Url)) {
                if (url.isBlank()) continue
                try {
                    val result = ServerClient.fetchDevices(url)
                    if (slot == 1) raw1 = result.rawJson else raw2 = result.rawJson
                    successCount++
                } catch (e: Exception) {
                    if (firstError == null) {
                        val shortUrl = url.removePrefix("http://")
                            .removePrefix("https://")
                            .trimEnd('/')
                        firstError = "连不上 $shortUrl"
                    }
                }
            }
            if (successCount > 0) {
                prefs.saveFetchSuccess(raw1, raw2, System.currentTimeMillis())
            } else {
                prefs.saveFetchError(firstError ?: "请先在手机上设置地址")
            }
        }

        val first = ServerClient.parseRows(prefs.lastDevice1Json).firstOrNull()
        val second = ServerClient.parseRows(prefs.lastDevice2Json).firstOrNull()
        val layout = buildLayout(prefs, first, second, prefs.lastError)

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
            // 底部“刷新后”计时用动态表达式，由系统每秒重绘，不用唤醒 app，也不需要刷新间隔
            // 清空 state，防止 lastClickableId 残留导致每次显示都刷新
            .setState(StateBuilders.State.Builder().build())
            .build()
    }

    private fun buildLayout(
        prefs: WatchPrefs,
        first: ServerClient.Row?,
        second: ServerClient.Row?,
        errorText: String?
    ): LayoutElementBuilders.LayoutElement {
        val contentBuilder = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.wrap())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setPadding(
                        ModifiersBuilders.Padding.Builder()
                            .setAll(DimensionBuilders.dp(12f))
                            .build()
                    )
                    .build()
            )
            .addContent(text("手机电量", 11f, MUTED, LayoutElementBuilders.FONT_WEIGHT_MEDIUM))
            .addContent(verticalSpacer(5f))
        // 获取失败时在标题下显示原因,避免点了“获取”看起来毫无反应
        if (!errorText.isNullOrBlank()) {
            contentBuilder.addContent(
                text(errorText, 9f, ERROR, LayoutElementBuilders.FONT_WEIGHT_MEDIUM)
            )
            contentBuilder.addContent(verticalSpacer(2f))
        }
        val content = contentBuilder
            .addContent(deviceRow("三", first, PINK))
            .addContent(verticalSpacer(3f))
            .addContent(deviceRow("s22u", second, AMBER))
            .addContent(verticalSpacer(10f))
            .addContent(fetchButton())
            .addContent(verticalSpacer(6f))
            .addContent(elapsedRow(prefs.lastUpdateMs))
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(BG)
                            .build()
                    )
                    .build()
            )
            .addContent(content)
            .build()
    }

    private fun deviceRow(
        label: String,
        row: ServerClient.Row?,
        accent: ColorBuilders.ColorProp
    ): LayoutElementBuilders.LayoutElement {
        val hasValue = row?.online == true && row.battery != null
        // 名称和数字作为一个整体居中（外层 Column 已是居中对齐）
        return LayoutElementBuilders.Row.Builder()
            .setWidth(DimensionBuilders.wrap())
            .setHeight(DimensionBuilders.wrap())
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(text(label, 15f, accent, LayoutElementBuilders.FONT_WEIGHT_BOLD))
            .addContent(horizontalSpacer(3f))
            .addContent(text(":", 18f, MUTED, LayoutElementBuilders.FONT_WEIGHT_BOLD))
            .addContent(horizontalSpacer(3f))
            .addContent(
                text(
                    valueText(row),
                    20f,
                    if (hasValue) BLUE else MUTED,
                    LayoutElementBuilders.FONT_WEIGHT_BOLD
                )
            )
            .build()
    }

    private fun fetchButton(): LayoutElementBuilders.LayoutElement {
        val clickable = ModifiersBuilders.Clickable.Builder()
            .setId(CLICK_ID)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.wrap())
            .setHeight(DimensionBuilders.wrap())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(clickable)
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(BUTTON)
                            .setCorner(
                                ModifiersBuilders.Corner.Builder()
                                    .setRadius(DimensionBuilders.dp(20f))
                                    .build()
                            )
                            .build()
                    )
                    .setPadding(
                        ModifiersBuilders.Padding.Builder()
                            .setStart(DimensionBuilders.dp(22f))
                            .setEnd(DimensionBuilders.dp(22f))
                            .setTop(DimensionBuilders.dp(7f))
                            .setBottom(DimensionBuilders.dp(7f))
                            .build()
                    )
                    .build()
            )
            .addContent(text("获取", 13f, WHITE, LayoutElementBuilders.FONT_WEIGHT_BOLD))
            .build()
    }

    /** “刷新后”行：距上次成功刷新过了多久，每秒自动跳动。 */
    private fun elapsedRow(anchorMs: Long): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Row.Builder()
            .setWidth(DimensionBuilders.wrap())
            .setHeight(DimensionBuilders.wrap())
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(text("刷新后", 12f, MUTED, LayoutElementBuilders.FONT_WEIGHT_NORMAL))
            .addContent(horizontalSpacer(4f))
            .addContent(
                if (anchorMs > 0) {
                    dynamicElapsedText(anchorMs)
                } else {
                    text("--:--", 12f, TIME, LayoutElementBuilders.FONT_WEIGHT_MEDIUM)
                }
            )
            .build()

    /**
     * 距上次刷新的时长 HH:mm:ss：
     *  - 用“上次刷新时刻 → 系统当前时刻”的动态表达式，手表自己每秒重绘；
     *  - 刷新成功后会以新的刷新时刻重建，于是自动从 00:00:00 开始；
     *  - 不支持动态表达式的手表会退回构建小部件时的静态值。
     */
    private fun dynamicElapsedText(anchorMs: Long): LayoutElementBuilders.Text {
        val twoDigits = DynamicBuilders.DynamicInt32.IntFormatter.Builder()
            .setMinIntegerDigits(2)
            .build()
        val totalSeconds = DynamicBuilders.DynamicInstant
            .withSecondsPrecision(Instant.ofEpochMilli(anchorMs))
            .durationUntil(DynamicBuilders.DynamicInstant.platformTimeWithSecondsPrecision())
            .toIntSeconds()
        // 用总秒数换算，超过一天也不会像 getHoursPart() 那样绕回 0 点
        val hours = totalSeconds.div(3600)
        val minutes = totalSeconds.div(60).rem(60)
        val seconds = totalSeconds.rem(60)
        val dynamicText = hours.format(twoDigits)
            .concat(DynamicBuilders.DynamicString.constant(":"))
            .concat(minutes.format(twoDigits))
            .concat(DynamicBuilders.DynamicString.constant(":"))
            .concat(seconds.format(twoDigits))

        return LayoutElementBuilders.Text.Builder()
            .setText(
                TypeBuilders.StringProp.Builder(
                    formatElapsed(System.currentTimeMillis() - anchorMs)
                )
                    .setDynamicValue(dynamicText)
                    .build()
            )
            // 预留“00:00:00”的宽度，避免每秒数字变化时布局抖动
            .setLayoutConstraintsForDynamicText(
                TypeBuilders.StringLayoutConstraint.Builder("00:00:00").build()
            )
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(12f))
                    .setColor(TIME)
                    .setWeight(LayoutElementBuilders.FONT_WEIGHT_MEDIUM)
                    .build()
            )
            .build()
    }

    private fun text(
        value: String,
        sizeSp: Float,
        color: ColorBuilders.ColorProp,
        weight: Int
    ): LayoutElementBuilders.Text =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(sizeSp))
                    .setColor(color)
                    .setWeight(weight)
                    .build()
            )
            .build()

    private fun verticalSpacer(dp: Float): LayoutElementBuilders.Spacer =
        LayoutElementBuilders.Spacer.Builder()
            .setWidth(DimensionBuilders.dp(0f))
            .setHeight(DimensionBuilders.dp(dp))
            .build()

    private fun horizontalSpacer(dp: Float): LayoutElementBuilders.Spacer =
        LayoutElementBuilders.Spacer.Builder()
            .setWidth(DimensionBuilders.dp(dp))
            .setHeight(DimensionBuilders.dp(1f))
            .build()

    private fun valueText(row: ServerClient.Row?): String = when {
        row == null -> "—"
        !row.online -> "离线"
        row.battery == null -> "--"
        // 充电中：数字后面加闪电 emoji（️ 保证按彩色 emoji 渲染）
        row.charging -> "${row.battery}⚡️"
        else -> row.battery.toString()
    }

    /** 静态兜底：把“距上次刷新的毫秒数”格式化成 HH:mm:ss。 */
    private fun formatElapsed(elapsedMs: Long): String {
        val totalSeconds = (elapsedMs / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = totalSeconds % 3600 / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds)
    }

    private companion object {
        const val CLICK_ID = "refresh"
        const val RESOURCES_VERSION = "1"

        val BG = ColorBuilders.argb(0xFF0B1220.toInt())
        val WHITE = ColorBuilders.argb(0xFFFFFFFF.toInt())
        val MUTED = ColorBuilders.argb(0xFF8B97A8.toInt())
        val BLUE = ColorBuilders.argb(0xFF4F8DF7.toInt())
        val PINK = ColorBuilders.argb(0xFFFF7EAF.toInt())
        val AMBER = ColorBuilders.argb(0xFFE0A45C.toInt())
        val BUTTON = ColorBuilders.argb(0xFF2563EB.toInt())
        val TIME = ColorBuilders.argb(0xFFCCD6E4.toInt())
        val ERROR = ColorBuilders.argb(0xFFFF6B6B.toInt())
    }
}
