#!/usr/bin/env python3
"""电脑侧：与 RKH 手机端直传的常驻端（LocalSend 式）。

两种用法：
  1) 收：手机分享面板选「发送到电脑」或在中转站里发文件/文字，电脑端自动落到 Downloads，
     不弹确认、不进任何对话。
  2) 发：把文件丢进放置目录（默认 ~/Desktop/发送到手机），脚本发现新文件就上传给手机，
     手机侧落到 Download/。

手机端会主动 POST /api/peer/hello 报到（App 启动、换网时），这里据此记下手机地址与 token，
所以手机换 IP 不用手改配置。

只用标准库，方便直接跑：
    python peer.py --port 8081 --token 1234
    python peer.py --watch "C:\\Users\\Kaede\\Desktop\\发送到手机"

接口（与手机端同构）：
    GET  /api/peer/status
    POST /api/peer/hello            {"url": "...", "token": "..."}  手机报到
    POST /api/transfer/upload?name= 原始字节流，落 Downloads（重名加序号）
    POST /api/transfer/text         {"text": "...", "from": "..."}
    GET  /api/transfer/records      传输记录
"""

from __future__ import annotations

import argparse
import json
import mimetypes
import os
import re
import subprocess
import sys
import threading
import time
import uuid
import urllib.error
import urllib.request
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse, parse_qs, unquote

STATE_DIR = Path.home() / ".lanbridge"
STATE_FILE = STATE_DIR / "state.json"
RECORD_FILE = STATE_DIR / "records.json"
DEFAULT_DOWNLOADS = Path.home() / "Downloads"


def downloads_dir() -> Path:
    """接收目录：优先用 state.json 里配置的，没配就落到系统 Downloads。"""
    configured = load_state().get("download_dir") or ""
    path = Path(configured) if configured else DEFAULT_DOWNLOADS
    path.mkdir(parents=True, exist_ok=True)
    return path


def downloads_display() -> str:
    """给界面/日志看的接收目录字符串。"""
    return str(downloads_dir())

_lock = threading.Lock()

# 收到文件/文本时的回调（窗口版用它弹 Windows toast）；headless 版保持 None
on_received = None


def _fire_received(record: dict) -> None:
    """收到东西后通知界面层；回调异常不影响接收流程。"""
    try:
        if on_received is not None:
            on_received(record)
    except Exception as exc:
        print(f"[回调] 出错：{exc}")


# ---- headless 模式的 Windows toast（懒加载：只有收到东西才 import，常驻时零开销）
_notifier = None
_notifier_ready = False


def _lazy_toast(title: str, message: str) -> None:
    global _notifier, _notifier_ready
    if not _notifier_ready:
        _notifier_ready = True
        try:
            from windows_toasts import WindowsToaster

            _notifier = WindowsToaster("中转站")
        except Exception:
            _notifier = None
    if _notifier is None:
        return
    try:
        from windows_toasts import Toast

        _notifier.show_toast(Toast([title, message]))
    except Exception:
        pass


def toast_text(record: dict) -> tuple[str, str]:
    """收到东西时通知栏要显示的两行：标题 + 正文（托盘版和 headless 共用）。"""
    if record.get("kind") == "TEXT":
        return "收到一条文字", (record.get("text") or "")[:120]
    return "收到文件", record.get("fileName") or ""


def headless_notify(record: dict) -> None:
    """headless 的默认回调：弹一条 toast，不占常驻内存（首次收到才加载库）。"""
    _lazy_toast(*toast_text(record))


# ---------------------------------------------------------------- 状态读写

def _load_json(path: Path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return default


def _save_json(path: Path, data) -> None:
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    tmp.replace(path)


def load_state() -> dict:
    return _load_json(STATE_FILE, {"peer_url": "", "peer_token": ""})


def save_state(state: dict) -> None:
    _save_json(STATE_FILE, state)


def load_records() -> list:
    return _load_json(RECORD_FILE, [])


def _update_record(record_id: str, status: str, error: str | None) -> None:
    """按 id 更新一条记录的状态（发送完成后回写）。"""
    with _lock:
        records = load_records()
        for item in records:
            if item["id"] == record_id:
                item["status"] = status
                item["error"] = error
        _save_json(RECORD_FILE, records)


def delete_record(record_id: str) -> bool:
    """按 id 删掉一条传输记录；返回是否真的删到了。"""
    with _lock:
        records = load_records()
        keep = [item for item in records if item.get("id") != record_id]
        if len(keep) == len(records):
            return False
        _save_json(RECORD_FILE, keep)
        return True


def add_record(record: dict) -> None:
    with _lock:
        records = load_records()
        records.insert(0, record)
        _save_json(RECORD_FILE, records[:300])


# ---------------------------------------------------------------- 文件落盘

def sanitize_name(raw: str) -> str:
    """去掉路径分隔符和非法字符，只留纯文件名。"""
    name = os.path.basename((raw or "").replace("\\", "/")).strip()
    name = re.sub(r'[\\/:*?"<>|\x00-\x1f]', "_", name).strip()
    return name if name and name not in (".", "..") else "file"


def unique_path(directory: Path, raw_name: str) -> Path:
    """重名不覆盖：a.png -> a(1).png -> a(2).png。"""
    directory.mkdir(parents=True, exist_ok=True)
    name = sanitize_name(raw_name)
    target = directory / name
    if not target.exists():
        return target
    stem = Path(name).stem
    suffix = Path(name).suffix
    index = 1
    while True:
        candidate = directory / f"{stem}({index}){suffix}"
        if not candidate.exists():
            return candidate
        index += 1


def decode_header(value: str | None) -> str:
    """还原 HTTP 头里的中文。

    头只能走 latin-1，手机端塞的是 UTF-8 中文，读回来是「að©ðð」这种乱码；
    按 latin-1 编回字节再按 UTF-8 解一次就还原了。
    """
    if not value:
        return ""
    try:
        return value.encode("latin-1", "ignore").decode("utf-8", "ignore").strip()
    except Exception:
        return value.strip()


def _json_body(raw: bytes) -> dict:
    """把请求体解析成 dict：空体或坏 JSON 一律给空 dict，端点自己判空。"""
    try:
        parsed = json.loads(raw.decode("utf-8") or "{}")
        return parsed if isinstance(parsed, dict) else {}
    except Exception:
        return {}


def guess_content_type(path: Path) -> str:
    """按扩展名给 Content-Type：图片/视频要让浏览器直接内联显示，不能给 octet-stream。"""
    guessed, _ = mimetypes.guess_type(path.name)
    return guessed or "application/octet-stream"


def open_file_foreground(path: Path) -> None:
    """用系统默认程序打开文件，并尽量把它的窗口提到最前。

    直接 os.startfile 拉起的窗口经常被浏览器压在后面：Windows 的前台锁不允许
    非前台进程抢焦点。这里再起一个隐藏的 PowerShell，等窗口出来后用
    WScript.Shell.AppActivate 按标题（看图器标题一般以文件名开头）把它激活。
    """
    os.startfile(str(path))  # type: ignore[attr-defined]
    title = str(path.name).replace("'", "")
    script = (
        "Start-Sleep -Milliseconds 800; "
        "$shell = New-Object -ComObject WScript.Shell; "
        "if (-not $shell.AppActivate('" + title + "')) { "
        "$null = $shell.AppActivate('" + str(path.stem).replace("'", "") + "') }"
    )
    subprocess.Popen(
        ["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", script],
        creationflags=0x08000000,  # CREATE_NO_WINDOW：不闪黑框
    )


def recycle_file(path: Path) -> bool:
    """把文件删到回收站（SHFileOperation + FOF_ALLOWUNDO），删错了还能找回。

    页面上的「删除」走这里，而不是直接 unlink：中转站收到的是用户自己的文件，
    误删代价比多留一个回收站条目大。失败时退回直接删除并返回 False。
    """
    try:
        import ctypes
        from ctypes import wintypes

        class SHFILEOPSTRUCTW(ctypes.Structure):
            _fields_ = [
                ("hwnd", wintypes.HWND),
                ("wFunc", wintypes.UINT),
                ("pFrom", wintypes.LPCWSTR),
                ("pTo", wintypes.LPCWSTR),
                ("fFlags", ctypes.c_uint16),
                ("fAnyOperationsAborted", wintypes.BOOL),
                ("hNameMappings", ctypes.c_void_p),
                ("lpszProgressTitle", wintypes.LPCWSTR),
            ]

        FO_DELETE = 3
        FOF_SILENT = 0x0004
        FOF_NOCONFIRMATION = 0x0010
        FOF_ALLOWUNDO = 0x0040

        operation = SHFILEOPSTRUCTW()
        operation.wFunc = FO_DELETE
        # pFrom 要求「路径 + 两个 \0」结尾的双字符串
        # （create_unicode_buffer 自带结尾 \0，再补一个）
        operation.pFrom = ctypes.cast(
            ctypes.create_unicode_buffer(str(path) + "\0"), wintypes.LPCWSTR
        )
        operation.fFlags = FOF_ALLOWUNDO | FOF_NOCONFIRMATION | FOF_SILENT
        code = ctypes.windll.shell32.SHFileOperationW(ctypes.byref(operation))
        if code == 0 and not operation.fAnyOperationsAborted:
            return True
    except Exception as exc:
        print(f"[删除] 回收站失败，退回直接删除：{exc}")
    try:
        path.unlink()
        return False
    except OSError:
        return False


def find_download(raw_name: str) -> Path | None:
    """在接收目录里按文件名找回文件。

    已发出去的文件会被 watch_folder 挪进 .done/，这里兜一下，
    保证页面上的旧记录在文件挪走之后仍然能预览。
    """
    name = sanitize_name(raw_name)
    if name in ("", ".", ".."):
        return None
    root = downloads_dir()
    for candidate in (root / name, root / ".done" / name):
        if candidate.is_file():
            return candidate
    return None


def is_chunked(handler) -> bool:
    """手机端（Android HttpURLConnection）常常走 chunked，没有 Content-Length。"""
    return "chunked" in (handler.headers.get("Transfer-Encoding") or "").lower()


def read_body(handler) -> bytes:
    """把请求体整段读出来，兼容 Content-Length 与 chunked 两种写法。"""
    if not is_chunked(handler):
        length = int(handler.headers.get("Content-Length") or 0)
        return handler.rfile.read(length) if length else b""
    parts: list[bytes] = []
    while True:
        line = handler.rfile.readline().strip()
        if not line:
            break
        size = int(line.split(b";")[0], 16)
        if size == 0:
            handler.rfile.readline()  # 结尾的空行
            break
        parts.append(handler.rfile.read(size))
        handler.rfile.read(2)  # 每个 chunk 后面的 CRLF
    return b"".join(parts)


def save_stream_chunked(handler) -> Path:
    """chunked 上传：边读 chunk 边写文件，不整份进内存。"""
    name = (parse_qs(urlparse(handler.path).query).get("name") or ["file"])[0]
    target = unique_path(downloads_dir(), name)
    with target.open("wb") as out:
        while True:
            line = handler.rfile.readline().strip()
            if not line:
                break
            size = int(line.split(b";")[0], 16)
            if size == 0:
                handler.rfile.readline()
                break
            remaining = size
            while remaining > 0:
                chunk = handler.rfile.read(min(64 * 1024, remaining))
                if not chunk:
                    break
                out.write(chunk)
                remaining -= len(chunk)
            handler.rfile.read(2)
    return target


def save_stream(reader, raw_name: str, length: int | None) -> Path:
    """把请求体边读边写，几十 MB 也不占内存。

    必须**按 Content-Length 停**：以前是读到 EOF 才停，而客户端发完最后一段后在等响应、
    不会关连接，于是服务端一直阻塞在 read 上，双方互等到超时——
    表现就是「传得特别慢 / 手机报 timeout，但过一会儿电脑又收到了」。
    """
    target = unique_path(downloads_dir(), raw_name)
    remaining = length if (length is not None and length > 0) else None
    with target.open("wb") as out:
        while remaining is None or remaining > 0:
            want = 64 * 1024 if remaining is None else min(64 * 1024, remaining)
            chunk = reader.read(want)
            if not chunk:
                break
            out.write(chunk)
            if remaining is not None:
                remaining -= len(chunk)
    return target


# ---------------------------------------------------------------- 发给手机

def phone_bearer(state: dict, force: bool = False) -> str:
    """拿手机的接口 token：手机 hello 里给的是访问口令，要先换 JWT 再缓存。"""
    if not force and state.get("phone_jwt"):
        return state["phone_jwt"]
    password = state.get("peer_token") or ""
    if not password:
        return ""
    base = (state.get("peer_url") or "").rstrip("/")
    try:
        body = json.dumps({"password": password}).encode("utf-8")
        request = urllib.request.Request(base + "/api/auth/token", data=body, method="POST")
        request.add_header("Content-Type", "application/json")
        with urllib.request.urlopen(request, timeout=8) as response:
            token = json.loads(response.read().decode("utf-8")).get("token") or ""
        state["phone_jwt"] = token
        save_state(state)
        return token
    except Exception:
        return ""


def post_to_phone(path: str, data: bytes, content_type: str, timeout: int = 60) -> tuple[int, str]:
    """按记住的手机地址发一次 POST，返回 (状态码, 响应正文)。"""
    state = load_state()
    base = (state.get("peer_url") or "").rstrip("/")
    if not base:
        raise RuntimeError("还没收到手机的报到（peer_url 为空）")
    request = urllib.request.Request(base + path, data=data, method="POST")
    request.add_header("Content-Type", content_type)
    # 头只能是 latin-1：中文会报 UnicodeEncodeError，这里用 ASCII 名字
    request.add_header("X-Peer-Name", "PC")
    bearer = phone_bearer(state)
    if bearer:
        request.add_header("Authorization", "Bearer " + bearer)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status, response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:
        # 401 说明缓存的 JWT 过期了：换一次再重试
        if error.code == 401:
            bearer = phone_bearer(state, force=True)
            if bearer:
                retry = urllib.request.Request(base + path, data=data, method="POST")
                retry.add_header("Content-Type", content_type)
                retry.add_header("X-Peer-Name", "PC")
                retry.add_header("Authorization", "Bearer " + bearer)
                with urllib.request.urlopen(retry, timeout=timeout) as response:
                    return response.status, response.read().decode("utf-8", "replace")
        return error.code, error.read().decode("utf-8", "replace") if error.fp else ""


def send_file_to_phone(path: Path) -> None:
    """把本地文件传给手机，结果写进记录。"""
    record = {
        "id": uuid.uuid4().hex,
        "direction": "SENT",
        "kind": "FILE",
        "fileName": path.name,
        "sizeBytes": path.stat().st_size if path.exists() else 0,
        "peerLabel": "手机",
        "createdAtMs": int(time.time() * 1000),
        "status": "SENDING",
        "error": None,
    }
    add_record(record)
    try:
        data = path.read_bytes()
        name = urllib.request.quote(path.name, safe="")
        status, _ = post_to_phone("/api/transfer/upload?name=" + name, data, "application/octet-stream")
        ok = 200 <= status < 300
        record["status"] = "SUCCESS" if ok else "FAILED"
        if not ok:
            record["error"] = "HTTP " + str(status)
    except Exception as exc:  # 网络断了、手机没开……都只记失败
        record["status"] = "FAILED"
        record["error"] = str(exc)[:200]
    with _lock:
        records = load_records()
        for item in records:
            if item["id"] == record["id"]:
                item.update(record)
        _save_json(RECORD_FILE, records)
    print(f"[发送] {path.name} -> {record['status']}" + (f" ({record['error']})" if record.get("error") else ""))


# ---------------------------------------------------------------- HTTP 服务

class Handler(BaseHTTPRequestHandler):
    server_version = "LanBridge/0.1"

    def log_message(self, fmt, *args):  # 静默：只打自己的日志
        pass

    def _json(self, code: int, payload) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        try:
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except (ConnectionAbortedError, BrokenPipeError):
            # 对端提前断开（手机端超时/取消）不是错误，别刷屏
            pass

    def _authorized(self) -> bool:
        expected = self.server.token  # type: ignore[attr-defined]
        if not expected:
            return True
        header = self.headers.get("Authorization", "")
        return header == "Bearer " + expected

    def _send_file(self, path: Path) -> None:
        """把接收目录里的文件原样吐给浏览器（图片预览、下载都走它）。"""
        try:
            size = path.stat().st_size
            self.send_response(200)
            self.send_header("Content-Type", guess_content_type(path))
            self.send_header("Content-Length", str(size))
            # 页面每秒轮询一次；文件名是去重后的唯一名，可以放心让浏览器缓存，
            # 否则每次重绘都要重新拉一遍图片
            self.send_header("Cache-Control", "public, max-age=3600")
            self.end_headers()
            with path.open("rb") as source:
                while True:
                    chunk = source.read(64 * 1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
        except (ConnectionAbortedError, BrokenPipeError):
            # 浏览器取消加载（滚动走了 / 关窗口）不是错误
            pass

    def do_GET(self):
        parsed = urlparse(self.path)
        if parsed.path in ("/", "/ui"):
            page = (Path(__file__).parent / "ui.html").read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(page)))
            self.end_headers()
            self.wfile.write(page)
            return
        if parsed.path == "/api/file":
            # 页面预览图片用：本机页面（无 token）放行，其它来源要带 Bearer
            if self.client_address[0] not in ("127.0.0.1", "::1") and not self._authorized():
                self._json(403, {"error": "forbidden"})
                return
            name = (parse_qs(parsed.query).get("name") or [""])[0]
            target = find_download(name)
            if target is None:
                self._json(404, {"error": "not found"})
                return
            self._send_file(target)
            return
        if parsed.path == "/api/peer/status":
            state = load_state()
            self._json(200, {
                "ok": True,
                "peerUrl": state.get("peer_url", ""),
                "downloads": downloads_display(),
            })
            return
        if parsed.path == "/api/transfer/records":
            if not self._authorized():
                self._json(401, {"error": "unauthorized"})
                return
            self._json(200, load_records())
            return
        self._json(404, {"error": "not found"})

    def do_POST(self):
        parsed = urlparse(self.path)
        query = parse_qs(parsed.query)

        # 手机报到：记下地址与 token，之后由它主动刷新
        if parsed.path == "/api/peer/hello":
            raw = read_body(self)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception:
                payload = {}
            state = load_state()
            if payload.get("url"):
                state["peer_url"] = str(payload["url"]).rstrip("/")
            if payload.get("token") is not None:
                state["peer_token"] = str(payload.get("token") or "")
            save_state(state)
            print(f"[报到] 手机地址更新为 {state['peer_url']}")
            self._json(200, {"ok": True})
            return

        # 本机页面用的发送接口：页面拿不到 token，这里只给 127.0.0.1 放行
        if (
            parsed.path.startswith("/api/send/")
            or parsed.path.startswith("/api/open/")
            or parsed.path == "/api/transfer/delete"
        ):
            if self.client_address[0] not in ("127.0.0.1", "::1"):
                self._json(403, {"error": "local only"})
                return
            if parsed.path == "/api/open/downloads":
                try:
                    os.startfile(str(downloads_dir()))  # type: ignore[attr-defined]
                    self._json(200, {"ok": True})
                except Exception as exc:
                    self._json(500, {"error": str(exc)})
                return
            if parsed.path == "/api/open/file":
                # 用系统默认程序打开（图片就是系统看图器），和手机端「打开」一致
                payload = _json_body(read_body(self))
                target = find_download(str(payload.get("name") or ""))
                if target is None:
                    self._json(404, {"error": "not found"})
                    return
                try:
                    open_file_foreground(target)
                    self._json(200, {"ok": True})
                except Exception as exc:
                    self._json(500, {"error": str(exc)})
                return
            if parsed.path == "/api/open/reveal":
                # 在资源管理器里定位并选中这个文件（explorer /select 的参数要带引号）
                payload = _json_body(read_body(self))
                target = find_download(str(payload.get("name") or ""))
                if target is None:
                    self._json(404, {"error": "not found"})
                    return
                try:
                    subprocess.Popen(["explorer", "/select,", str(target)])
                    self._json(200, {"ok": True})
                except Exception as exc:
                    self._json(500, {"error": str(exc)})
                return
            if parsed.path == "/api/transfer/delete":
                # 删记录 + 删文件（.done 里的也一起清），页面上的「删除」走这里
                payload = _json_body(read_body(self))
                name = str(payload.get("name") or "")
                record_id = str(payload.get("id") or "")
                removed = False
                target = find_download(name) if name else None
                if target is not None:
                    try:
                        # 走回收站：删错了还能找回
                        recycle_file(target)
                        removed = True
                    except OSError as exc:
                        self._json(500, {"error": str(exc)})
                        return
                if record_id:
                    delete_record(record_id)
                self._json(200, {"ok": True, "removedFile": removed})
                return
            if parsed.path == "/api/send/text":
                raw = read_body(self)
                try:
                    payload = json.loads(raw.decode("utf-8") or "{}")
                except Exception:
                    payload = {}
                text = str(payload.get("text") or "").strip()
                if not text:
                    self._json(400, {"error": "empty text"})
                    return
                record = {
                    "id": uuid.uuid4().hex,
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
                add_record(record)
                try:
                    body = json.dumps({"text": text, "from": "PC"}, ensure_ascii=False).encode("utf-8")
                    status, _ = post_to_phone("/api/transfer/text", body, "application/json")
                    ok = 200 <= status < 300
                    _update_record(record["id"], "SUCCESS" if ok else "FAILED", None if ok else "HTTP " + str(status))
                    self._json(200 if ok else 502, {"status": status})
                except Exception as exc:
                    _update_record(record["id"], "FAILED", str(exc)[:200])
                    self._json(502, {"error": str(exc)})
                return
            if parsed.path == "/api/send/file":
                name = (query.get("name") or ["file"])[0]
                raw = read_body(self)
                temp = unique_path(downloads_dir(), name)
                temp.write_bytes(raw)
                send_file_to_phone(temp)
                self._json(200, {"ok": True})
                return

        if not self._authorized():
            self._json(401, {"error": "unauthorized"})
            return

        if parsed.path == "/api/transfer/text":
            raw = read_body(self)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception:
                payload = {}
            text = str(payload.get("text") or "").strip()
            if not text:
                self._json(400, {"error": "empty text"})
                return
            record = {
                "id": uuid.uuid4().hex,
                "direction": "RECEIVED",
                "kind": "TEXT",
                "fileName": text.splitlines()[0][:40],
                "text": text,
                "sizeBytes": len(text.encode("utf-8")),
                "peerLabel": str(payload.get("from") or "手机"),
                "createdAtMs": int(time.time() * 1000),
                "status": "SUCCESS",
                "error": None,
            }
            add_record(record)
            _fire_received(record)
            print(f"[收到] 文本 {len(text)} 字")
            self._json(201, {"ok": True})
            return

        if parsed.path == "/api/transfer/upload":
            name = (query.get("name") or ["file"])[0]
            # 手机端（Android HttpURLConnection）有时走 chunked，没有 Content-Length
            if is_chunked(self):
                target = save_stream_chunked(self)
            else:
                length = int(self.headers.get("Content-Length") or 0)
                target = save_stream(self.rfile, name, length)
            record = {
                "id": uuid.uuid4().hex,
                "direction": "RECEIVED",
                "kind": "FILE",
                "fileName": target.name,
                "sizeBytes": target.stat().st_size,
                "peerLabel": decode_header(self.headers.get("X-Peer-Name")) or "手机",
                "createdAtMs": int(time.time() * 1000),
                "status": "SUCCESS",
                "error": None,
            }
            add_record(record)
            _fire_received(record)
            print(f"[收到] {target.name} ({target.stat().st_size} B) -> {downloads_dir()}")
            self._json(201, {"name": target.name, "path": str(target)})
            return

        self._json(404, {"error": "not found"})


# ---------------------------------------------------------------- 放置目录监听

def watch_folder(directory: Path, interval: float = 2.0) -> None:
    """盯着放置目录，发现新文件就传给手机，传完挪进 .done 免得重复发。"""
    done_dir = directory / ".done"
    done_dir.mkdir(parents=True, exist_ok=True)
    print(f"[监听] {directory}")
    seen: set[str] = set()
    while True:
        try:
            for item in directory.iterdir():
                if not item.is_file() or item.name.startswith("."):
                    continue
                key = str(item) + "|" + str(item.stat().st_mtime)
                if key in seen:
                    continue
                if item.stat().st_size == 0:
                    continue
                seen.add(key)
                send_file_to_phone(item)
                try:
                    item.replace(done_dir / item.name)
                except Exception:
                    pass
        except Exception as exc:
            print(f"[监听] 出错：{exc}")
        time.sleep(interval)


def main() -> int:
    parser = argparse.ArgumentParser(description="RKH 电脑侧直传端")
    parser.add_argument("--port", type=int, default=8081, help="接收端口，默认 8081")
    parser.add_argument("--token", default="", help="与手机约定的 token，空表示不校验")
    parser.add_argument("--watch", default="", help="放置目录：丢进这里的文件会自动发给手机")
    parser.add_argument("--notify", action="store_true", help="收到文件时弹 Windows toast（默认关，省内存）")
    args = parser.parse_args()

    if args.notify:
        # 写进模块全局：_fire_received 读的是这个全局名
        globals()["on_received"] = headless_notify

    STATE_DIR.mkdir(parents=True, exist_ok=True)
    downloads_dir().mkdir(parents=True, exist_ok=True)

    if args.watch:
        threading.Thread(target=watch_folder, args=(Path(args.watch),), daemon=True).start()

    server = ThreadingHTTPServer(("0.0.0.0", args.port), Handler)
    server.token = args.token  # type: ignore[attr-defined]
    print(f"[启动] 监听 0.0.0.0:{args.port}，落盘目录 {downloads_display()}")
    print(f"[启动] 手机地址：{load_state().get('peer_url') or '(等手机报到)'}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n[退出]")
    return 0


if __name__ == "__main__":
    sys.exit(main())