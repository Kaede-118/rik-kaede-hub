#!/usr/bin/env python3
"""电脑端：托盘 + Edge 无边框窗口（不再用 tkinter）。

常驻部分仍是 peer.py 的 HTTP 服务（24MB）；这里只做两件事：
1. 托盘图标（pystray），菜单里有「打开界面 / 打开接收目录 / 退出」；
2. 「打开界面」用 msedge --app 打开本地页面，看起来就是一个独立应用窗口，
   没有标签页和地址栏，也不会拖一个 Chrome 出来。

    python app.py                 # 托盘 + 起服务
    python app.py --open          # 直接打开界面（服务已在跑时只开窗口）
"""

from __future__ import annotations

import argparse
import os
import socket
import subprocess
import sys
import threading
import time
import urllib.request
from pathlib import Path

import peer as core

try:
    import pystray
    from PIL import Image, ImageDraw

    HAS_TRAY = True
except Exception:
    HAS_TRAY = False

APP_ID = "LanBridge.Transfer"


def find_browser() -> list[str]:
    """优先 Edge（Windows 自带），退回 Chrome；都找不到就交给默认浏览器。"""
    candidates = [
        r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
        r"C:\Program Files\Microsoft\Edge\Application\msedge.exe",
        r"C:\Program Files\Google\Chrome\Application\chrome.exe",
        r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe",
    ]
    for path in candidates:
        if os.path.exists(path):
            return [path]
    return []


WINDOW_TITLE = "中转站"


def find_app_window(title: str) -> tuple[int, int, int, int] | None:
    """按窗口标题找到 Edge 的 app 窗口，返回 (x, y, 宽, 高)；找不到给 None。"""
    try:
        import ctypes
        from ctypes import wintypes
    except Exception:
        return None

    user32 = ctypes.windll.user32
    found: list[tuple[int, int, int, int]] = []
    callback_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def callback(hwnd, _param):
        length = user32.GetWindowTextLengthW(hwnd)
        if length == 0:
            return True
        buffer = ctypes.create_unicode_buffer(length + 1)
        user32.GetWindowTextW(hwnd, buffer, length + 1)
        if buffer.value != title or not user32.IsWindowVisible(hwnd):
            return True
        rect = wintypes.RECT()
        user32.GetWindowRect(hwnd, ctypes.byref(rect))
        found.append((rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top))
        return False

    user32.EnumWindows(callback_type(callback), 0)
    return found[0] if found else None


def track_window_size(title: str, interval: float = 3.0) -> None:
    """定时把窗口的位置/大小写进 state.json。

    Edge 的 --app 窗口不记自己上次的大小，每次都用同一个 --window-size，
    这里在窗口存在期间采样，下次 open_ui 时原样还原。
    """
    previous = None
    while True:
        rect = find_app_window(title)
        if rect and rect != previous:
            previous = rect
            try:
                state = core.load_state()
                state["window_pos"] = [rect[0], rect[1]]
                state["window_size"] = [rect[2], rect[3]]
                core.save_state(state)
            except Exception as exc:
                print(f"[窗口] 记录大小失败：{exc}")
        time.sleep(interval)


# WindowsToast 的通知通道要复用：每次新建会重复注册，通知可能不弹
_toaster = None


def _get_toaster(factory):
    """懒加载并复用同一个 WindowsToaster。"""
    global _toaster
    if _toaster is None:
        _toaster = factory("中转站")
    return _toaster


def activate_window() -> bool:
    """把已经存在的中转站窗口提到最前；没有窗口返回 False。

    后台进程不能直接抢焦点，借 WScript.Shell.AppActivate（explorer 侧转发）绕过去。
    """
    if find_app_window(WINDOW_TITLE) is None:
        return False
    script = (
        "$shell = New-Object -ComObject WScript.Shell; "
        "if (-not $shell.AppActivate('" + WINDOW_TITLE + "')) { exit 1 }"
    )
    try:
        result = subprocess.run(
            ["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", script],
            creationflags=0x08000000,
            timeout=5,
        )
        return result.returncode == 0
    except Exception:
        return False


def activate_or_open(port: int) -> None:
    """点通知时用：有窗口就提到前台，没有就开一个。"""
    if activate_window():
        return
    open_ui(port)


def open_ui(port: int) -> None:
    """用 --app 打开无边框窗口；上次的大小与位置从 state.json 还原。"""
    url = "http://127.0.0.1:" + str(port) + "/ui"
    state = core.load_state()
    width, height = 560, 760
    size = state.get("window_size")
    if isinstance(size, list) and len(size) == 2:
        width, height = int(size[0]), int(size[1])
    args = ["--app=" + url, "--window-size=" + str(width) + "," + str(height)]
    position = state.get("window_pos")
    if isinstance(position, list) and len(position) == 2:
        args.append("--window-position=" + str(int(position[0])) + "," + str(int(position[1])))

    browser = find_browser()
    if browser:
        subprocess.Popen(browser + args)
    else:
        import webbrowser

        webbrowser.open(url)


class NoReuseHTTPServer(core.ThreadingHTTPServer):
    """禁止端口复用的 HTTP 服务：同一端口只允许一个实例监听。"""

    allow_reuse_address = False


def port_in_use(port: int) -> bool:
    """端口上是否已经有实例在监听。

    Windows 上 SO_REUSEADDR 允许两个进程绑同一个端口（两个都在 LISTENING，
    请求随机落到其中一个），所以不能只靠 bind 失败来判断，必须先连一下。
    """
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.settimeout(0.3)
        return probe.connect_ex(("127.0.0.1", port)) == 0


def build_icon():
    image = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((4, 4, 60, 60), radius=14, fill=(43, 122, 255, 255))
    draw.polygon([(18, 32), (34, 20), (34, 44)], fill=(255, 255, 255, 255))
    draw.rectangle((34, 28, 48, 36), fill=(255, 255, 255, 255))
    return image


def main() -> int:
    parser = argparse.ArgumentParser(description="中转站 · 电脑端")
    parser.add_argument("--port", type=int, default=8081)
    parser.add_argument("--token", default="")
    parser.add_argument("--open", action="store_true", help="启动后直接打开界面")
    # 兼容 start-peer.cmd 传的 --minimized：托盘版本来就是最小化启动，收到就忽略
    parser.add_argument("--minimized", action="store_true", help=argparse.SUPPRESS)
    args = parser.parse_args()

    core.STATE_DIR.mkdir(parents=True, exist_ok=True)
    core.downloads_dir().mkdir(parents=True, exist_ok=True)

    # 端口被占用说明常驻的 headless 已经在跑，这里只当托盘 + 窗口
    server = None
    if port_in_use(args.port):
        print("[提示] 端口 " + str(args.port) + " 已被常驻实例占用，只做托盘")
    else:
        try:
            # 用关闭端口复用的子类：否则两个实例能同时监听同一个端口，请求随机落到旧代码上
            server = NoReuseHTTPServer(("0.0.0.0", args.port), core.Handler)
            server.token = args.token  # type: ignore[attr-defined]
            threading.Thread(target=server.serve_forever, daemon=True).start()
            print("[启动] 服务已起在 0.0.0.0:" + str(args.port))
        except OSError:
            print("[提示] 端口 " + str(args.port) + " 已被占用，只做托盘")

    if args.open:
        # 先开界面，然后照常进托盘（不能 return，否则托盘就没了）
        open_ui(args.port)

    if not HAS_TRAY:
        print("[提示] 没装 pystray，界面地址：http://127.0.0.1:" + str(args.port) + "/ui")
        import webbrowser

        webbrowser.open("http://127.0.0.1:" + str(args.port) + "/ui")
        if server is not None:
            try:
                while True:
                    time.sleep(3600)
            except KeyboardInterrupt:
                return 0
        return 0

    def notify_received(record) -> None:
        """收到文件/文字时弹一条可点击的通知，点了把界面提到前台。

        以前用 pystray 的托盘气泡：它没有点击回调，所以点了没反应。
        现在优先用 Windows Toast（装了才启用），点通知走 on_activated；
        没装库时退回托盘气泡，只是点击无效。
        """
        title, message = core.toast_text(record)
        try:
            from windows_toasts import Toast, WindowsToaster

            toaster = _get_toaster(WindowsToaster)
            toast = Toast(text_fields=[title, message])
            toast.on_activated = lambda _args: activate_or_open(args.port)
            toaster.show_toast(toast)
            return
        except Exception:
            pass
        try:
            icon.notify(message, title)
        except Exception:
            pass

    core.on_received = notify_received

    icon = pystray.Icon(
        APP_ID,
        build_icon(),
        "中转站",
        pystray.Menu(
            pystray.MenuItem("打开界面", lambda: open_ui(args.port), default=True),
            pystray.MenuItem("打开接收目录", lambda: os.startfile(str(core.downloads_dir()))),  # type: ignore[attr-defined]
            pystray.MenuItem("退出", lambda: icon.stop()),
        ),
    )
    # 后台盯着窗口大小，关掉再开就能还原
    threading.Thread(target=track_window_size, args=(WINDOW_TITLE,), daemon=True).start()

    print("[托盘] 已启动，右键图标可打开界面")
    icon.run()

    if server is not None:
        server.shutdown()
    return 0


if __name__ == "__main__":
    sys.exit(main())
