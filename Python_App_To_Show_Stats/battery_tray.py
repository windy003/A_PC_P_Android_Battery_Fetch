#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""局域网手机电量 —— Win11 任务栏托盘显示

从 Server/app.py 的 /devices 接口定时轮询,给每台手机显示一个托盘图标:
  * 图标底色按设备区分(config.json 里配置),数字就是电量百分比
  * 鼠标悬停看完整信息,左键单击 = 立即刷新,右键 = 菜单
  * 粉 = 三折叠,棕 = S22 Ultra(默认配置,可自行修改)
  * 未充电时电量数字为白色;充电中为蓝色

运行:
  pip install -r requirements.txt
  python battery_tray.py          # 带控制台,方便看日志
  run.cmd                         # 后台运行,不弹黑框

配置见同目录 config.json。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import logging
import subprocess
import sys
import threading
import time
import webbrowser
import zlib
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Optional

import pystray
import requests
from PIL import Image, ImageDraw, ImageFont
from pystray import Menu, MenuItem

APP_DIR = Path(__file__).resolve().parent
DEFAULT_CONFIG_PATH = APP_DIR / "config.json"

# Windows 从 ICO 里按系统图标尺寸(32x32)取图,再缩放显示到托盘,
# 所以底图直接按 32x32 画,数字最清晰。
ICON_SIZE = 32

OFFLINE_BG = (107, 114, 128)   # 设备离线:灰
ERROR_BG = (185, 28, 28)       # 连不上服务器:红
EMPTY_BG = (75, 85, 99)        # 没有设备:蓝灰

ONLINE_TEXT_COLOR = (255, 255, 255)   # 未充电电量数字:白
CHARGING_TEXT_COLOR = (0, 191, 255)   # 充电中电量数字:蓝

FONT_CANDIDATES = (
    Path(r"C:\Windows\Fonts\arialbd.ttf"),
    Path(r"C:\Windows\Fonts\segoeuib.ttf"),
    Path(r"C:\Windows\Fonts\msyhbd.ttc"),
)

DEFAULT_CONFIG: dict[str, Any] = {
    "server": "http://127.0.0.1:5010",
    "poll_seconds": 30,
    "request_timeout": 20,
    "devices": [
        {
            "match": ["三折叠", "mate xt", "matext", "trifold"],
            "label": "三折叠",
            "color": "#E91E63",
        },
        {
            "match": ["s22u", "s22 ultra", "s22ultra", "sm-s908"],
            "label": "S22 Ultra",
            "color": "#8B5A2B",
        },
    ],
    "fallback_colors": [
        "#1E88E5", "#43A047", "#FB8C00",
        "#8E24AA", "#00897B", "#C0CA33",
    ],
}

log = logging.getLogger("battery_tray")

_font_cache: dict[int, ImageFont.FreeTypeFont] = {}


# --------------------------------------------------------------------------- #
# 图标绘制
# --------------------------------------------------------------------------- #

def _font(size: int) -> ImageFont.FreeTypeFont:
    if size not in _font_cache:
        font: Optional[ImageFont.FreeTypeFont] = None
        for path in FONT_CANDIDATES:
            try:
                font = ImageFont.truetype(str(path), size)
                break
            except OSError:
                continue
        _font_cache[size] = font or ImageFont.load_default()
    return _font_cache[size]


def _fit_font(draw: ImageDraw.ImageDraw, text: str,
              max_w: int, max_h: int) -> ImageFont.FreeTypeFont:
    """在 max_w x max_h 里放得下的最大粗体字号。"""
    for size in range(max_h, 5, -1):
        f = _font(size)
        box = draw.textbbox((0, 0), text, font=f)
        if box[2] - box[0] <= max_w and box[3] - box[1] <= max_h:
            return f
    return _font(6)


def render_icon(text: str, bg: tuple[int, int, int],
                text_color: tuple[int, int, int] = ONLINE_TEXT_COLOR
                ) -> Image.Image:
    """圆角色块 + 粗体数字,例如电量 '82'。

    未充电时 text_color 为白色,充电中传蓝色;
    Windows 任务栏托盘只有 16~32px,所以只画一个颜色块和数字,
    不画电池壳、百分号等细节(会糊成一团),完整信息放在 tooltip 里。
    """
    img = Image.new("RGBA", (ICON_SIZE, ICON_SIZE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    draw.rounded_rectangle(
        (0, 0, ICON_SIZE - 1, ICON_SIZE - 1),
        radius=max(3, round(ICON_SIZE * 0.25)),
        fill=bg + (255,),
    )
    font = _fit_font(draw, text, ICON_SIZE - 4, round(ICON_SIZE * 0.82))
    box = draw.textbbox((0, 0), text, font=font)
    w, h = box[2] - box[0], box[3] - box[1]
    draw.text(
        ((ICON_SIZE - w) / 2 - box[0], (ICON_SIZE - h) / 2 - box[1]),
        text, font=font, fill=text_color + (255,),
    )
    return img


def parse_color(value: Any, default: tuple[int, int, int] = (30, 136, 229)
                ) -> tuple[int, int, int]:
    """'#E91E63' / 'E91E63' / '#e16' -> (233, 30, 99)。解析失败用默认色。"""
    if isinstance(value, (list, tuple)) and len(value) >= 3:
        try:
            return tuple(int(c) & 0xFF for c in value[:3])  # type: ignore[return-value]
        except (TypeError, ValueError):
            return default
    s = str(value or "").strip().lstrip("#")
    if len(s) == 3:
        s = "".join(ch * 2 for ch in s)
    if len(s) != 6:
        return default
    try:
        return tuple(int(s[i:i + 2], 16) for i in (0, 2, 4))  # type: ignore[return-value]
    except ValueError:
        return default


# --------------------------------------------------------------------------- #
# 配置
# --------------------------------------------------------------------------- #

def load_config(path: Path) -> dict[str, Any]:
    if not path.exists():
        path.write_text(json.dumps(DEFAULT_CONFIG, ensure_ascii=False, indent=2),
                        encoding="utf-8")
        log.info("已生成默认配置 %s", path)
        data: dict[str, Any] = {}
    else:
        with path.open(encoding="utf-8") as f:
            data = json.load(f)
        if not isinstance(data, dict):
            raise ValueError("config.json 顶层必须是 JSON 对象")

    cfg = dict(DEFAULT_CONFIG)
    cfg.update(data)

    # 简单校验,避免坏配置把程序搞崩
    if not isinstance(cfg.get("devices"), list):
        cfg["devices"] = []
    if not isinstance(cfg.get("fallback_colors"), list) or not cfg["fallback_colors"]:
        cfg["fallback_colors"] = DEFAULT_CONFIG["fallback_colors"]
    try:
        cfg["poll_seconds"] = max(5, int(cfg.get("poll_seconds", 30)))
    except (TypeError, ValueError):
        cfg["poll_seconds"] = 30
    try:
        cfg["request_timeout"] = max(3, int(cfg.get("request_timeout", 20)))
    except (TypeError, ValueError):
        cfg["request_timeout"] = 20
    cfg["server"] = str(cfg.get("server") or "").rstrip("/")
    return cfg


def match_color(cfg: dict[str, Any], row: dict[str, Any]
                ) -> tuple[str, tuple[int, int, int]]:
    """按 config 里的 match 关键字找设备的标签和颜色。"""
    key = str(row.get("deviceId") or row.get("name") or "")
    haystack = f"{row.get('name', '')} {row.get('deviceId', '')}".lower()
    for rule in cfg["devices"]:
        if not isinstance(rule, dict):
            continue
        patterns = rule.get("match", [])
        if isinstance(patterns, str):
            patterns = [patterns]
        for pat in patterns:
            if pat and str(pat).lower() in haystack:
                label = str(rule.get("label") or row.get("name") or pat)
                return label, parse_color(rule.get("color"))
    palette = cfg["fallback_colors"]
    color = palette[zlib.crc32(key.encode("utf-8")) % len(palette)]
    return str(row.get("name") or key), parse_color(color)


# --------------------------------------------------------------------------- #
# 设备状态
# --------------------------------------------------------------------------- #

@dataclass
class DeviceState:
    key: str
    name: str
    label: str
    color: tuple[int, int, int]
    ip: str = ""
    battery: Optional[int] = None
    charging: Optional[bool] = None
    online: bool = False
    updated: float = 0.0          # 最近一次拿到在线数据的时刻
    stale: bool = False           # 最近一次查询服务器失败
    icon: Optional[pystray.Icon] = None
    rendered: Optional[tuple[str, tuple[int, int, int], tuple[int, int, int]]] = field(
        default=None, repr=False)

    # -- 展示文本 -----------------------------------------------------------
    def icon_text(self) -> str:
        if self.online and self.battery is not None:
            return str(self.battery)
        return "?"

    def badge_color(self) -> tuple[int, int, int]:
        return self.color if self.online else OFFLINE_BG

    def icon_text_color(self) -> tuple[int, int, int]:
        """在线且正在充电时,电量数字用蓝色;否则白色。"""
        if self.online and self.charging and self.battery is not None:
            return CHARGING_TEXT_COLOR
        return ONLINE_TEXT_COLOR

    def status_text(self) -> str:
        if not self.online:
            if self.battery is not None:
                return f"{self.label} · 离线 · 上次 {self.battery}%"
            return f"{self.label} · 离线"
        if self.battery is None:
            return f"{self.label} · 电量未知"
        text = f"{self.label} · {self.battery}%"
        if self.charging:
            text += " · ⚡充电中"
        return text

    def tooltip(self) -> str:
        text = self.status_text()
        if self.ip:
            text += f" · {self.ip}"
        if self.updated:
            text += f" · {time.strftime('%H:%M:%S', time.localtime(self.updated))}"
        if self.stale:
            text += " · 服务器未连接"
        return text[:120]


# --------------------------------------------------------------------------- #
# 托盘应用
# --------------------------------------------------------------------------- #

class BatteryTray:
    def __init__(self, config_path: Path):
        self.config_path = config_path
        self.config = load_config(config_path)
        self.devices: dict[str, DeviceState] = {}
        self.placeholder: Optional[pystray.Icon] = None
        self.placeholder_kind: Optional[str] = None
        self.status_text = "正在连接服务器…"
        self._stop = False
        self._wake = threading.Event()
        self.restart_requested = False

    # -- 菜单 ---------------------------------------------------------------
    def _device_menu(self, ds: DeviceState) -> Menu:
        return Menu(
            MenuItem(lambda item: ds.status_text(), None, enabled=False),
            MenuItem("刷新(&S)", lambda icon, item: self._wake.set(), default=True),
            MenuItem("打开服务器网页", self._open_web),
            MenuItem("重新加载配置", self._reload_config),
            Menu.SEPARATOR,
            MenuItem("重启(&R)", self._request_restart),
            MenuItem("退出(&X)", self._request_quit),
        )

    def _placeholder_menu(self) -> Menu:
        return Menu(
            MenuItem(lambda item: self.status_text, None, enabled=False),
            MenuItem("刷新(&S)", lambda icon, item: self._wake.set(), default=True),
            MenuItem("打开服务器网页", self._open_web),
            MenuItem("重新加载配置", self._reload_config),
            Menu.SEPARATOR,
            MenuItem("重启(&R)", self._request_restart),
            MenuItem("退出(&X)", self._request_quit),
        )

    # -- 菜单动作 -----------------------------------------------------------
    def _open_web(self, icon=None, item=None) -> None:
        url = self.config.get("server") or ""
        if url:
            webbrowser.open(url)

    def _reload_config(self, icon=None, item=None) -> None:
        try:
            self.config = load_config(self.config_path)
        except Exception:  # noqa: BLE001 - 配置文件坏了也不能让托盘挂掉
            log.exception("重新加载配置失败")
            return
        log.info("配置已重新加载")
        self._wake.set()

    def _request_quit(self, icon=None, item=None) -> None:
        log.info("收到退出请求")
        self._stop = True
        self._wake.set()

    def _request_restart(self, icon=None, item=None) -> None:
        log.info("收到重启请求")
        self.restart_requested = True
        self._stop = True
        self._wake.set()

    def restart(self) -> None:
        """退出后(托盘已清理)用同样的解释器和参数重新启动一个进程。"""
        args = [sys.executable, str(Path(__file__).resolve()), *sys.argv[1:]]
        log.info("正在重启: %s", " ".join(args))
        kwargs: dict[str, Any] = {"cwd": str(APP_DIR), "close_fds": True}
        if sys.platform == "win32":
            # 独立进程组 + 脱离控制台:关掉原窗口/按 Ctrl+C 不会带走新进程
            kwargs["creationflags"] = (
                getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0x00000200)
                | getattr(subprocess, "DETACHED_PROCESS", 0x00000008)
            )
        else:
            kwargs["start_new_session"] = True
        try:
            subprocess.Popen(args, **kwargs)
        except Exception:  # noqa: BLE001 - 新进程起不来也要把原因写进日志
            log.exception("重启失败,请手动运行 battery_tray.py")

    # -- 图标创建 / 更新 -----------------------------------------------------
    @staticmethod
    def _icon_name(key: str) -> str:
        return "battery_" + hashlib.md5(key.encode("utf-8")).hexdigest()[:10]

    def _create_device_icon(self, ds: DeviceState) -> None:
        ds.icon = pystray.Icon(
            self._icon_name(ds.key),
            render_icon(ds.icon_text(), ds.badge_color(), ds.icon_text_color()),
            ds.tooltip(),
            self._device_menu(ds),
        )
        ds.rendered = (ds.icon_text(), ds.badge_color(), ds.icon_text_color())
        ds.icon.run_detached()
        log.info("已创建设备托盘图标: %s (%s)", ds.label, ds.key)
        # run_detached 后 setup 线程里才显示,这里不用等

    def _update_device_icon(self, ds: DeviceState) -> None:
        if ds.icon is None:
            return
        current = (ds.icon_text(), ds.badge_color(), ds.icon_text_color())
        if current != ds.rendered:
            try:
                ds.icon.icon = render_icon(*current)
                ds.rendered = current
            except Exception:  # noqa: BLE001
                log.exception("更新 %s 的图标失败", ds.label)
        try:
            ds.icon.title = ds.tooltip()
            ds.icon.update_menu()
        except Exception:  # noqa: BLE001
            log.exception("更新 %s 的提示失败", ds.label)

    def _set_placeholder(self, text: str, bg: tuple[int, int, int],
                         status: str, kind: str) -> None:
        self.status_text = status
        img = render_icon(text, bg)
        if self.placeholder is None:
            self.placeholder = pystray.Icon(
                "battery_status", img, status, self._placeholder_menu())
            self.placeholder_kind = kind
            self.placeholder.run_detached()
            log.info("已创建状态托盘图标: %s", kind)
            return
        self.placeholder.icon = img
        self.placeholder.title = status[:120]
        self.placeholder.update_menu()
        self.placeholder_kind = kind

    def _remove_placeholder(self) -> None:
        if self.placeholder is not None:
            try:
                self.placeholder.stop()
            except Exception:  # noqa: BLE001
                pass
            self.placeholder = None
            self.placeholder_kind = None

    # -- 数据 ---------------------------------------------------------------
    def _fetch_devices(self) -> list[dict[str, Any]]:
        url = f"{self.config['server']}/devices"
        with requests.Session() as session:
            session.trust_env = False  # 绕开系统代理,局域网直连
            resp = session.get(
                url,
                timeout=self.config["request_timeout"],
                proxies={"http": None, "https": None},
            )
            resp.raise_for_status()
            data = resp.json()
        if not isinstance(data, list):
            raise ValueError("/devices 返回的不是数组")
        return data

    def _refresh_once(self) -> None:
        try:
            rows = self._fetch_devices()
        except Exception as exc:  # noqa: BLE001
            log.warning("查询服务器失败: %s", exc)
            for ds in self.devices.values():
                ds.stale = True
                self._update_device_icon(ds)
            if not self.devices:
                self._set_placeholder(
                    "!", ERROR_BG,
                    f"连不上服务器 {self.config['server']}(请先启动 Server/app.py)",
                    "error")
            return

        self._apply_rows(rows)
        if not self.devices:
            self._set_placeholder("—", EMPTY_BG,
                                  "服务器上没有已注册的设备", "empty")
        else:
            self._remove_placeholder()

    def _apply_rows(self, rows: list[dict[str, Any]]) -> None:
        seen: set[str] = set()
        for row in rows:
            if not isinstance(row, dict):
                continue
            key = str(row.get("deviceId") or row.get("name") or "").strip()
            if not key:
                continue
            seen.add(key)
            label, color = match_color(self.config, row)
            ds = self.devices.get(key)
            if ds is None:
                ds = DeviceState(
                    key=key,
                    name=str(row.get("name") or key),
                    label=label,
                    color=color,
                )
                self.devices[key] = ds
                self._create_device_icon(ds)
            ds.name = str(row.get("name") or ds.name)
            ds.label = label
            ds.color = color
            ds.ip = str(row.get("ip") or ds.ip)
            ds.online = bool(row.get("online"))
            battery = row.get("battery")
            ds.battery = int(battery) if isinstance(battery, (int, float)) else None
            charging = row.get("charging")
            ds.charging = charging if isinstance(charging, bool) else None
            ds.stale = False
            if ds.online:
                ds.updated = time.time()
            self._update_device_icon(ds)

        # 服务器上已经不存在(注销/下线)的设备,移除图标
        for key in list(self.devices):
            if key in seen:
                continue
            ds = self.devices.pop(key)
            if ds.icon is not None:
                try:
                    ds.icon.stop()
                except Exception:  # noqa: BLE001
                    pass
                log.info("设备已移除: %s", ds.label)

    # -- 主循环 -------------------------------------------------------------
    def run(self) -> None:
        log.info("电量托盘启动,服务器 %s,轮询间隔 %ss",
                 self.config["server"], self.config["poll_seconds"])
        # 先放一个占位图标,避免首轮请求前托盘里什么都没有
        self._set_placeholder("…", EMPTY_BG, "正在连接服务器…", "waiting")
        try:
            while not self._stop:
                self._refresh_once()
                if self.devices:
                    self._remove_placeholder()
                elif self.placeholder is None:
                    self._set_placeholder("…", EMPTY_BG,
                                          "正在连接服务器…", "waiting")
                self._wake.wait(timeout=self.config["poll_seconds"])
                self._wake.clear()
        except KeyboardInterrupt:
            log.info("收到 Ctrl+C")
        finally:
            self.shutdown()

    def shutdown(self) -> None:
        for ds in list(self.devices.values()):
            if ds.icon is not None:
                try:
                    ds.icon.stop()
                except Exception:  # noqa: BLE001
                    pass
        self._remove_placeholder()
        log.info("电量托盘已退出")


# --------------------------------------------------------------------------- #
# 入口
# --------------------------------------------------------------------------- #

def setup_logging(verbose: bool) -> None:
    # 只输出到控制台,不写日志文件;pythonw 下没有控制台就不记录日志
    handlers: list[logging.Handler] = []
    if sys.stderr is not None:
        handlers.append(logging.StreamHandler())
    logging.basicConfig(
        level=logging.DEBUG if verbose else logging.INFO,
        format="%(asctime)s %(levelname)s %(message)s",
        handlers=handlers,
        force=True,
    )
    # Pillow 在 DEBUG 级别会把每个插件都打印一遍,压掉
    logging.getLogger("PIL").setLevel(logging.INFO)
    logging.getLogger("urllib3").setLevel(logging.INFO)


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Win11 任务栏显示手机电量")
    parser.add_argument("--config", default=str(DEFAULT_CONFIG_PATH),
                        help="配置文件路径(默认: 同目录 config.json)")
    parser.add_argument("--verbose", action="store_true", help="输出调试日志")
    parser.add_argument("--check", action="store_true",
                        help="只查询一次服务器并打印结果,不启动托盘")
    args = parser.parse_args(argv)

    setup_logging(args.verbose)
    app = BatteryTray(Path(args.config))

    if args.check:
        try:
            rows = app._fetch_devices()
        except Exception as exc:  # noqa: BLE001
            print(f"查询失败: {exc}")
            return 1
        for row in rows:
            if not isinstance(row, dict):
                continue
            label, _ = match_color(app.config, row)
            state = f"{row.get('battery')}%" if row.get("online") else "离线"
            print(f"{label}: {state}  ({row.get('name')} @ {row.get('ip')})")
        if not rows:
            print("服务器上还没有设备注册。")
        return 0

    app.run()
    if app.restart_requested:
        app.restart()
    return 0


if __name__ == "__main__":
    sys.exit(main())
