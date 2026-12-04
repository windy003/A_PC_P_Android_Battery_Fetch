# 手表电量小部件（Wear OS）

适用于 **三星 Galaxy Watch 5 Pro**（Wear OS 3+）。用 Wear OS **Tile（小部件）** 显示两台手机（“三”和“s22u”）的电量。

## 行为

- 手表表盘**左滑**即可看到“电量小部件”。
- 滑到小部件时只读取本地缓存，**不会自动联网**。
- 只有点 **“获取”** 按钮才去服务器刷新一次电量。
- 数值只显示百分数数字（不带 `%`），蓝色显示。
- 服务器默认地址：`http://192.168.2.56:5010`（可在手表 App 设置页修改）。

## 编译与安装

1. 用 Android Studio 打开 `Android_Watch_APP` 文件夹，等待 Gradle 同步。
2. 手表开启开发者选项 → 无线调试，电脑执行：
   ```powershell
   adb pair <手表IP>:<配对端口>
   adb connect <手表IP>:<调试端口>
   ```
3. 在 Android Studio 选择手表设备运行，或：
   ```powershell
   .\gradlew assembleDebug
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   ```

## 添加小部件

1. 手表在主表盘向左滑，进入小部件列表。
2. 滑到最后的 **“+”**（添加小部件）。
3. 在列表里找到 **“电量小部件”**，点选添加。
4. 左滑到该小部件，点 **“获取”** 读取电量。

> 手表和运行 `Server/app.py` 的电脑需要在同一局域网；如果手表没连 Wi‑Fi，部分情况会通过配对的手机联网，可能访问不到电脑，建议手表连接同一 Wi‑Fi。

## 修改默认服务器

- 手表 App 图标打开设置页，修改“服务器地址”并保存；留空则使用默认地址。
- 或修改 `app/src/main/java/com/example/batterywatch/WatchPrefs.kt` 里的 `DEFAULT_SERVER_URL`。
