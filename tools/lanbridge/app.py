#!/usr/bin/env python3
"""电脑侧：带窗口的直传小工具（LocalSend 式）。

复用同目录 peer.py 的收发逻辑，只加一层 tkinter 界面：
- 顶部：手机地址 + 连接状态（手机报到后自动刷新）
- 中间：传输记录（时间 / 方向 / 名字 / 状态）
- 底部：发送文件、发送文字、打开 Downloads、监听放置目录开关

只用标准库（tkinter + http.server），不需要装任何包：
    python app.py            # 默认端口 8081
    python app.py --port 8081 --token 1234
"""

from __future__ import annotations

import argparse
import json
import os
import threading
import time
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

import peer as core

POLL_MS = 1000


class App:
    def __init__(self, root: tk.Tk, port: int, token: str, watch_dir: str) -> None:
        self.root = root
        self.port = port
        self.token = token
        self.watch_dir = watch_dir
        self.watching = False

        root.title("中转站 · 电脑端")
        root.geometry("720x520")
        root.minsize(600, 420)

        # ---- 顶部状态
        top = ttk.Frame(root, padding=(12, 10))
        top.pack(fill="x")
        self.status_var = tk.StringVar(value="等待手机报到…")
        ttk.Label(top, textvariable=self.status_var, font=("Segoe UI", 10, "bold")).pack(side="left")
        ttk.Button(top, text="刷新", command=self.refresh_status).pack(side="right")

        # ---- 传输记录
        body = ttk.Frame(root, padding=(12, 0))
        body.pack(fill="both", expand=True)
        columns = ("time", "direction", "name", "size", "status")
        self.tree = ttk.Treeview(body, columns=columns, show="headings", height=14)
        headings = {
            "time": ("时间", 120),
            "direction": ("方向", 80),
            "name": ("内容", 260),
            "size": ("大小", 90),
            "status": ("状态", 100),
        }
        for key, (title, width) in headings.items():
            self.tree.heading(key, text=title)
            self.tree.column(key, width=width, anchor="w")
        scroll = ttk.Scrollbar(body, orient="vertical", command=self.tree.yview)
        self.tree.configure(yscrollcommand=scroll.set)
        self.tree.pack(side="left", fill="both", expand=True)
        scroll.pack(side="right", fill="y")

        # ---- 底部操作
        bottom = ttk.Frame(root, padding=(12, 10))
        bottom.pack(fill="x")
        ttk.Button(bottom, text="发送文件", command=self.send_file).pack(side="left")
        ttk.Button(bottom, text="打开 Downloads", command=self.open_downloads).pack(side="left", padx=6)
        self.watch_btn = ttk.Button(bottom, text="监听放置目录：关", command=self.toggle_watch)
        self.watch_btn.pack(side="left")

        row = ttk.Frame(root, padding=(12, 0, 12, 12))
        row.pack(fill="x")
        self.text_var = tk.StringVar()
        entry = ttk.Entry(row, textvariable=self.text_var)
        entry.pack(side="left", fill="x", expand=True)
        entry.bind("<Return>", lambda _event: self.send_text())
        ttk.Button(row, text="发送文字", command=self.send_text).pack(side="left", padx=6)

        self.refresh_status()
        self.refresh_records()
        root.after(POLL_MS, self.poll)

    # ---------------- 后台动作

    def refresh_status(self) -> None:
        state = core.load_state()
        url = state.get("peer_url") or ""
        if not url:
            self.status_var.set("等待手机报到…（在手机中转站里填一次电脑地址即可）")
            return
        # 手机侧接口要 token，这里不主动探活，报到过就算在线
        self.status_var.set(f"手机：{url}")

    def refresh_records(self) -> None:
        records = core.load_records()
        self.tree.delete(*self.tree.get_children())
        for item in records[:200]:
            ts = time.strftime("%m-%d %H:%M", time.localtime(item.get("createdAtMs", 0) / 1000))
            direction = "← 手机" if item.get("direction") == "RECEIVED" else "→ 手机"
            name = item.get("text") or item.get("fileName") or ""
            name = name.replace("\n", " ")[:60]
            size = item.get("sizeBytes") or 0
            size_text = f"{size / 1024 / 1024:.1f} MB" if size >= 1024 * 1024 else f"{max(size // 1024, 0)} KB"
            status = {"SUCCESS": "成功", "FAILED": "失败", "SENDING": "传输中"}.get(item.get("status"), item.get("status"))
            self.tree.insert("", "end", values=(ts, direction, name, size_text, status))

    def send_file(self) -> None:
        path = filedialog.askopenfilename(title="选择要发送的文件")
        if not path:
            return
        threading.Thread(target=self._send_file_worker, args=(Path(path),), daemon=True).start()

    def _send_file_worker(self, path: Path) -> None:
        core.send_file_to_phone(path)
        self.root.after(0, self.refresh_records)

    def send_text(self) -> None:
        text = self.text_var.get().strip()
        if not text:
            return
        self.text_var.set("")
        threading.Thread(target=self._send_text_worker, args=(text,), daemon=True).start()

    def _send_text_worker(self, text: str) -> None:
        record = {
            "id": core.uuid.uuid4().hex,
            "direction": "SENT",
            "kind": "TEXT",
            "fileName": text.splitlines()[0][:40],
            "text": text,
            "sizeBytes": len(text.encode("utf-8")),
            "peerLabel": "手机",
            "createdAtMs": int(time.time() * 1000),
            "status": "SENDING",
            "error": None,
        }
        core.add_record(record)
        try:
            body = json.dumps({"text": text, "from": "电脑"}, ensure_ascii=False).encode("utf-8")
            status, _ = core.post_to_phone("/api/transfer/text", body, "application/json")
            record["status"] = "SUCCESS" if 200 <= status < 300 else "FAILED"
        except Exception as exc:
            record["status"] = "FAILED"
            record["error"] = str(exc)[:200]
        with core._lock:
            records = core.load_records()
            for item in records:
                if item["id"] == record["id"]:
                    item.update(record)
            core._save_json(core.RECORD_FILE, records)
        self.root.after(0, self.refresh_records)

    def toggle_watch(self) -> None:
        if self.watching:
            self.watching = False
            self.watch_btn.configure(text="监听放置目录：关")
            return
        if not self.watch_dir:
            messagebox.showinfo("提示", "没有配置放置目录，启动时用 --watch 指定")
            return
        Path(self.watch_dir).mkdir(parents=True, exist_ok=True)
        self.watching = True
        self.watch_btn.configure(text="监听放置目录：开（" + self.watch_dir + "）")
        threading.Thread(target=core.watch_folder, args=(Path(self.watch_dir),), daemon=True).start()

    def open_downloads(self) -> None:
        core.DOWNLOADS.mkdir(parents=True, exist_ok=True)
        os.startfile(str(core.DOWNLOADS))  # type: ignore[attr-defined]

    # ---------------- 轮询刷新

    def poll(self) -> None:
        self.refresh_records()
        self.root.after(POLL_MS, self.poll)


def main() -> int:
    parser = argparse.ArgumentParser(description="中转站 · 电脑端窗口版")
    parser.add_argument("--port", type=int, default=8081)
    parser.add_argument("--token", default="")
    parser.add_argument("--watch", default=str(Path.home() / "Desktop" / "发送到手机"))
    args = parser.parse_args()

    core.STATE_DIR.mkdir(parents=True, exist_ok=True)
    core.DOWNLOADS.mkdir(parents=True, exist_ok=True)

    # 接收端跑在后台线程，界面只管展示与发送
    server = core.ThreadingHTTPServer(("0.0.0.0", args.port), core.Handler)
    server.token = args.token  # type: ignore[attr-defined]
    threading.Thread(target=server.serve_forever, daemon=True).start()

    root = tk.Tk()
    App(root, args.port, args.token, args.watch)
    try:
        root.mainloop()
    except KeyboardInterrupt:
        pass
    server.shutdown()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
