# 局域网电量监控

在同一局域网内,查看各台安装了“电量监控”App 的安卓手机的实时电量。
**不再需要电脑上的服务器**:每台手机自己就是一个 HTTP 接口,其他 App 直接填手机地址即可。

## 结构

```
AndroidApp_To_Get_Stats/   安卓“电量监控”App:读取本机电量,提供 HTTP JSON 接口
Android_App_To_Show_Stats/ 安卓“电量小部件”:桌面 1×1 小部件,显示两台手机电量
Android_Watch_APP/         手表 App:Wear OS 小部件(Tile)
Python_App_To_Show_Stats/  Win11 任务栏托盘:显示各手机电量
```

## 工作原理

1. 要显示电量的手机上安装 `AndroidApp_To_Get_Stats`,打开 App 点「启动服务」。
2. 服务在手机前台常驻监听端口 8080,界面会显示本机地址(如 `http://192.168.2.10:8080/battery`)。
3. 其他 App(安卓小部件 / 手表 / 电脑托盘)里直接填这个地址 `IP:8080` 即可显示电量。

### 手机端 HTTP API

- `GET /battery` 返回单个设备 JSON:

```json
{
  "deviceId": "xxxx-xxxx",
  "name": "三折叠",
  "battery": 82,
  "charging": false,
  "plugged": 0,
  "online": true,
  "ip": "192.168.2.10"
}
```

- `GET /devices` 返回上面这个对象组成的单元素数组(兼容旧接口约定)。
- `GET /` 等同 `/battery`,方便直接在浏览器里打开查看。

## 一、安装“电量监控”App(提供接口的手机)

1. 用 **Android Studio** 打开 `AndroidApp_To_Get_Stats` 文件夹,连上手机点 Run 安装。
2. 填好“本机显示名称”(如“三折叠”),点「启动服务」,通知栏会常驻服务通知。
3. 界面上会显示 `http://<本机IP>:8080/battery`,把它填进其他 App。
   - 也可以只记 `IP:8080`,其他 App 会自动补全 `http://` 和 `/battery`。

> 手机和要显示电量的设备必须在同一个 WiFi 下。
> 部分手机需给 App 关闭“电池优化 / 后台限制”,否则息屏后服务可能被杀。
> App 支持开机自启;点过「停止服务」后不再自启。

## 二、安卓小部件(Android_App_To_Show_Stats)

1. 打开 `Android_App_To_Show_Stats` 工程安装到要显示小部件的手机上。
2. App 里已默认填好两台手机:**三** = `192.168.2.94:8080`,**s22u** = `192.168.2.135:8080`
   (留空也会使用默认地址)。IP 变了可以手动改,填完点「保存并刷新小部件」或「测试连接」。
3. 回到桌面 → 长按空白处 → 小部件 → 找到“电量小部件”→ 拖到桌面。
   小部件每 1 分钟自动刷新一次,底部 `00:00` 计时显示距上次成功刷新过了多久。

## 三、手表 App(Android_Watch_APP)

安装后默认地址已写好:手机 1 = `192.168.2.94:8080`(三),手机 2 = `192.168.2.135:8080`(s22u),
留空即用默认;需要时可打开设置页修改并保存。
手表左滑到“电量小部件”,点「获取」才刷新。

## 四、Win11 任务栏托盘(Python_App_To_Show_Stats)

```powershell
cd Python_App_To_Show_Stats
pip install -r requirements.txt
python battery_tray.py
```

`config.json` 的 `servers` 已默认写好两台手机地址(留空会自动使用默认值):

```json
"servers": ["http://192.168.2.94:8080", "http://192.168.2.135:8080"]
```

也可以双击 `run_Python_App_To_Show_Stats_In_Tray.cmd` 后台运行。
菜单里的「打开手机地址」会在浏览器里打开第一台手机的接口。

## 常见问题

- **显示“离线 / 连不上”**:确认两台设备在同一 WiFi、手机上“电量监控”App 的服务在运行(通知栏有常驻通知),且 App 界面显示的 IP 没有变。
- **IP 变了**:路由器重新分配了手机 IP。回到手机上的“电量监控”App 看最新地址,在其他 App 里改一下即可。
- **手机重启后**:已启动过服务的手机开机后会自动拉起服务(除非点过「停止服务」)。
