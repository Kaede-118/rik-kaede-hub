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


def open_ui(port: int) -> None:
    """用 --app 打开无边框窗口；找不到浏览器就退回默认浏览器。"""
    url = "http://127.0.0.1:" + str(port) + "/ui"
    browser = find_browser()
    if browser:
        subprocess.Popen(browser + ["--app=" + url, "--window-size=560,760"])
    else:
        import webbrowser

        webbrowser.open(url)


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
    args = parser.parse_args()

    core.STATE_DIR.mkdir(parents=True, exist_ok=True)
    core.downloads_dir().mkdir(parents=True, exist_ok=True)

    # 端口被占用说明常驻的 headless 已经在跑，这里只当托盘 + 窗口
    server = None
    try:
        server = core.ThreadingHTTPServer(("0.0.0.0", args.port), core.Handler)
        server.token = args.token  # type: ignore[attr-defined]
        threading.Thread(target=server.serve_forever, daemon=True).start()
        print("[启动] 服务已起在 0.0.0.0:" + str(args.port))
    except OSError:
        print("[提示] 端口 " + str(args.port) + " 已被常驻实例占用，只做托盘")

    if args.open:
        open_ui(args.port)
        if server is None:
            return 0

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
    print("[托盘] 已启动，右键图标可打开界面")
    icon.run()

    if server is not None:
        server.shutdown()
    return 0


if __name__ == "__main__":
    sys.exit(main())
