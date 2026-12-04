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
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.text.SimpleDateFormat
import java.util.Date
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
            try {
                val result = ServerClient.fetchDevices(prefs.serverUrl)
                prefs.saveFetchSuccess(result.rawJson, System.currentTimeMillis())
            } catch (e: Exception) {
                prefs.saveFetchError(e.message ?: e.javaClass.simpleName)
            }
        }

        val rows = ServerClient.parseRows(prefs.lastDevicesJson)
        val layout = buildLayout(prefs, rows)

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
            // 清空 state，防止 lastClickableId 残留导致每次显示都刷新
            .setState(StateBuilders.State.Builder().build())
            .build()
    }

    private fun buildLayout(
        prefs: WatchPrefs,
        rows: List<ServerClient.Row>
    ): LayoutElementBuilders.LayoutElement {
        val first = ServerClient.findDevice(rows, DEVICE1_KEYWORDS)
        val second = ServerClient.findDevice(rows, DEVICE2_KEYWORDS)

        val statusText = when {
            prefs.lastError != null && prefs.lastUpdateMs > 0 ->
                "获取失败 · 上次 ${formatTime(prefs.lastUpdateMs)}"
            prefs.lastError != null -> "获取失败 · 再点一次"
            prefs.lastUpdateMs > 0 -> "上次 ${formatTime(prefs.lastUpdateMs)}"
            else -> "点下方“获取”按钮"
        }
        val statusColor = if (prefs.lastError != null) RED else MUTED

        val content = LayoutElementBuilders.Column.Builder()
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
            .addContent(deviceRow("三", first, PINK))
            .addContent(verticalSpacer(3f))
            .addContent(deviceRow("s22u", second, AMBER))
            .addContent(verticalSpacer(10f))
            .addContent(fetchButton())
            .addContent(verticalSpacer(4f))
            .addContent(text(statusText, 10f, statusColor, LayoutElementBuilders.FONT_WEIGHT_NORMAL))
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

    private fun formatTime(ms: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    private companion object {
        const val CLICK_ID = "refresh"
        const val RESOURCES_VERSION = "1"

        val DEVICE1_KEYWORDS = listOf("三折叠", "mate xt", "matext", "trifold")
        val DEVICE2_KEYWORDS = listOf("s22u", "s22 ultra", "s22ultra", "sm-s908")

        val BG = ColorBuilders.argb(0xFF0B1220.toInt())
        val WHITE = ColorBuilders.argb(0xFFFFFFFF.toInt())
        val MUTED = ColorBuilders.argb(0xFF8B97A8.toInt())
        val BLUE = ColorBuilders.argb(0xFF4F8DF7.toInt())
        val PINK = ColorBuilders.argb(0xFFFF7EAF.toInt())
        val AMBER = ColorBuilders.argb(0xFFE0A45C.toInt())
        val RED = ColorBuilders.argb(0xFFFF6B6B.toInt())
        val BUTTON = ColorBuilders.argb(0xFF2563EB.toInt())
    }
}
