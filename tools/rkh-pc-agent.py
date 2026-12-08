#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""RKH 电脑通道守护脚本 v2（单文件、只用 Python 标准库）。

手机端 RikkaHub 通过局域网 HTTP 调用它，读写并执行电脑上的命令：

    GET  /api/v1/pc/ping
    GET  /api/v1/pc/ls?path=D:/work[&limit=500&depth=1]
    GET  /api/v1/pc/read?path=D:/work/notes.md[&encoding=utf-8]
    POST /api/v1/pc/write      {"path": "...", "content": "...", "expected_mtime": 1764700000, "encoding": "utf-8"}
    GET  /api/v1/pc/grep?pattern=TODO&path=D:/work[&glob=*.kt&max_matches=200&timeout_ms=15000]
    POST /api/v1/pc/run        {"command": "git status", "cwd": "D:/work", "timeout_ms": 120000}

鉴权：请求头 X-RKH-Token，口令由 --token 指定。
只读场景用 --readonly 启动，而不是另外给一个口令。

用法：
    python rkh-pc-agent.py --root D:/work --port 8765 --token 你的口令
    python rkh-pc-agent.py --root D:/work --port 8765 --token 你的口令 --readonly

安全：
    * 所有路径先 realpath 再校验必须落在 --root 内，越界返回 403 code=outside_root；
    * 只读 token 或 --readonly 时写/执行返回 403 code=readonly；
    * 不跟随软链出根目录；
    * 写文件支持 expected_mtime 乐观锁，冲突返回 409 code=conflict；
    * 读、写、搜索都有大小与超时上限。
"""

import argparse
import fnmatch
import json
import os
import re
import socket
import subprocess
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse

# ── 上限 ──
MAX_READ_BYTES = 256 * 1024
MAX_WRITE_BYTES = 8 * 1024 * 1024
MAX_LS_ENTRIES = 2000
MAX_LS_DEPTH = 3
MAX_GREP_MATCHES_CAP = 1000
MAX_GREP_FILES = 5000
MAX_GREP_FILE_BYTES = 512 * 1024
MAX_RUN_TIMEOUT_SECONDS = 600
MAX_BODY_BYTES = 16 * 1024 * 1024

# 遍历时跳过的目录
SKIP_DIRS = {".git", ".svn", "node_modules", "__pycache__", ".gradle", "build", "dist", ".idea", ".venv"}

# 支持的编码
ENCODINGS = ("utf-8", "utf-8-sig", "gbk", "gb18030", "utf-16")


class ApiError(Exception):
    """带 HTTP 状态码与机器可读 code 的业务错误。"""

    def __init__(self, status, code, message):
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message


class Config:
    """运行期配置，由命令行参数填充。"""

    root = ""
    write_token = ""
    readonly = False


def resolve_path(raw):
    """把手机传来的路径收敛到根目录之内。

    绝对路径直接用，相对路径拼到 root 下；无论哪种都先 abspath 再 realpath，
    然后校验是否仍在 root 内（防 ../ 穿越与软链跳出）。
    """
    if not raw:
        raise ApiError(400, "invalid", "path is required")
    raw = unquote(str(raw)).strip()
    if not raw:
        raise ApiError(400, "invalid", "path is required")

    root = os.path.realpath(Config.root)
    candidate = raw if os.path.isabs(raw) else os.path.join(root, raw)
    realized = os.path.realpath(candidate)

    try:
        inside = os.path.commonpath(
            [os.path.normcase(root), os.path.normcase(realized)]
        ) == os.path.normcase(root)
    except ValueError:
        inside = False
    if not inside:
        raise ApiError(403, "outside_root", "path is outside the allowed root: " + raw)
    return realized


def decode_bytes(data, preferred=None):
    """解码字节：优先用调用方指定的编码，其次按常见顺序尝试。"""
    order = list(ENCODINGS)
    if preferred and preferred in ENCODINGS:
        order.remove(preferred)
        order.insert(0, preferred)
    for encoding in order:
        try:
            return data.decode(encoding), encoding
        except (UnicodeDecodeError, LookupError):
            continue
    return data.decode("latin-1", errors="replace"), "latin-1"


def looks_binary(data):
    """含 NUL 字节就认为不是文本。"""
    return b"\x00" in data[:4096]


def require_read(token):
    if token and token == Config.write_token:
        return
    raise ApiError(401, "auth", "invalid or missing X-RKH-Token")


def require_write(token):
    if Config.readonly or not Config.write_token:
        raise ApiError(403, "readonly", "server is running in readonly mode")
    if token != Config.write_token:
        raise ApiError(403, "readonly", "this token has no write permission")
    return


def to_int(value, default, low, high):
    """把可选参数收敛到安全区间。"""
    try:
        number = int(value)
    except (TypeError, ValueError):
        number = default
    return max(low, min(high, number))


def do_ping():
    return {"ok": True, "root": Config.root, "readonly": Config.readonly}


def do_ls(query):
    """列目录：limit 限制条数，depth 控制递归层数。"""
    path = resolve_path(query.get("path", [""])[0])
    if not os.path.isdir(path):
        raise ApiError(404, "not_found", "not a directory: " + path)

    limit = to_int(query.get("limit", ["500"])[0], 500, 1, MAX_LS_ENTRIES)
    depth = to_int(query.get("depth", ["1"])[0], 1, 1, MAX_LS_DEPTH)

    entries = []
    truncated = False
    base_depth = path.rstrip(os.sep).count(os.sep)
    for current, dirs, files in os.walk(path):
        dirs[:] = sorted(d for d in dirs if d not in SKIP_DIRS and not d.startswith("."))
        level = current.rstrip(os.sep).count(os.sep) - base_depth
        if level >= depth:
            dirs[:] = []
        for name in sorted(dirs) + sorted(files):
            full = os.path.join(current, name)
            try:
                stat = os.stat(full, follow_symlinks=False)
                is_dir = os.path.isdir(full) and not os.path.islink(full)
            except OSError:
                continue
            entries.append({
                "name": name,
                "path": full.replace("\\", "/"),
                "dir": is_dir,
                "size": 0 if is_dir else stat.st_size,
                "mtime": int(stat.st_mtime),
            })
            if len(entries) >= limit:
                truncated = True
                break
        if truncated:
            break

    entries.sort(key=lambda item: (not item["dir"], item["path"].lower()))
    return {"entries": entries, "truncated": truncated}


def do_read(query):
    """读文本文件：支持指定编码，超限截断，二进制拒绝。"""
    path = resolve_path(query.get("path", [""])[0])
    if not os.path.isfile(path):
        raise ApiError(404, "not_found", "not a file: " + path)

    encoding = query.get("encoding", [""])[0] or None
    size = os.path.getsize(path)
    with open(path, "rb") as handle:
        data = handle.read(MAX_READ_BYTES + 1)

    if looks_binary(data):
        raise ApiError(415, "binary", "binary file, refusing to read: " + path)
    truncated = len(data) > MAX_READ_BYTES
    text, used = decode_bytes(data[:MAX_READ_BYTES], encoding)
    return {
        "path": path.replace("\\", "/"),
        "size": size,
        "encoding": used,
        "content": text,
        "truncated": truncated,
        "mtime": int(os.path.getmtime(path)),
    }


def do_write(payload, token):
    """写文件：支持 expected_mtime 乐观锁与指定编码。"""
    require_write(token)
    path = resolve_path(payload.get("path", ""))
    content = payload.get("content", "")
    if not isinstance(content, str):
        raise ApiError(400, "invalid", "content must be a string")
    if len(content.encode("utf-8")) > MAX_WRITE_BYTES:
        raise ApiError(413, "too_large", "content exceeds %d bytes" % MAX_WRITE_BYTES)

    # 乐观锁：调用方读过文件就带上 mtime，被别处改过时拒绝覆盖
    expected = payload.get("expected_mtime")
    if expected is not None:
        if not os.path.exists(path):
            raise ApiError(409, "conflict", "file no longer exists: " + path)
        current = int(os.path.getmtime(path))
        if current != int(expected):
            raise ApiError(
                409,
                "conflict",
                "file changed since it was read (current mtime %d, expected %s)" % (current, expected),
            )

    encoding = payload.get("encoding") or "utf-8"
    if encoding not in ENCODINGS:
        raise ApiError(400, "invalid", "unsupported encoding: " + str(encoding))

    parent = os.path.dirname(path)
    if parent and not os.path.isdir(parent):
        os.makedirs(parent, exist_ok=True)
    with open(path, "w", encoding=encoding, newline="") as handle:
        handle.write(content)
    return {
        "ok": True,
        "path": path.replace("\\", "/"),
        "size": os.path.getsize(path),
        "encoding": encoding,
        "mtime": int(os.path.getmtime(path)),
    }


def do_run(payload, token):
    """执行命令：cwd 必须落在根目录内，超时与只读模式都受限。"""
    require_write(token)
    command = payload.get("command")
    if not isinstance(command, str) or not command.strip():
        raise ApiError(400, "invalid", "command is required")
    cwd = resolve_path(payload.get("cwd") or Config.root)
    if not os.path.isdir(cwd):
        raise ApiError(404, "not_found", "cwd is not a directory: " + cwd)
    timeout = to_int(payload.get("timeout_ms", 120000), 120000, 1000, MAX_RUN_TIMEOUT_SECONDS * 1000) / 1000.0

    try:
        proc = subprocess.run(
            command,
            shell=True,
            cwd=cwd,
            capture_output=True,
            timeout=timeout,
        )
    except subprocess.TimeoutExpired:
        raise ApiError(408, "timeout", "command timed out after %d seconds" % timeout)

    stdout, _ = decode_bytes(proc.stdout)
    stderr, _ = decode_bytes(proc.stderr)
    return {
        "stdout": stdout[-64000:],
        "stderr": stderr[-64000:],
        "exit_code": proc.returncode,
        "cwd": cwd.replace("\\", "/"),
    }


def iter_files(base, glob, deadline):
    """在目录下按 glob 递归找文本文件，带数量与时间上限。"""
    count = 0
    for current, dirs, files in os.walk(base):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS and not d.startswith(".")]
        for name in files:
            if time.time() > deadline:
                return
            if glob and not fnmatch.fnmatch(name, glob):
                continue
            full = os.path.join(current, name)
            try:
                if os.path.getsize(full) > MAX_GREP_FILE_BYTES:
                    continue
            except OSError:
                continue
            yield full
            count += 1
            if count >= MAX_GREP_FILES:
                return


def do_grep(query):
    """按正则搜索文本文件；条数、文件数、耗时都有上限。"""
    pattern = query.get("pattern", [""])[0]
    if not pattern:
        raise ApiError(400, "invalid", "pattern is required")
    try:
        regex = re.compile(pattern)
    except re.error as exc:
        raise ApiError(400, "invalid", "invalid pattern: " + str(exc))

    base = resolve_path(query.get("path", [""])[0])
    if not os.path.isdir(base):
        raise ApiError(404, "not_found", "not a directory: " + base)

    glob = query.get("glob", [""])[0] or None
    max_matches = to_int(query.get("max_matches", ["200"])[0], 200, 1, MAX_GREP_MATCHES_CAP)
    timeout_ms = to_int(query.get("timeout_ms", ["15000"])[0], 15000, 1000, 60000)
    deadline = time.time() + timeout_ms / 1000.0

    matches = []
    truncated = False
    for full in iter_files(base, glob, deadline):
        try:
            with open(full, "rb") as handle:
                data = handle.read(MAX_GREP_FILE_BYTES)
        except OSError:
            continue
        if looks_binary(data):
            continue
        text, _encoding = decode_bytes(data)
        for number, line in enumerate(text.splitlines(), start=1):
            if regex.search(line):
                matches.append({
                    "path": full.replace("\\", "/"),
                    "line": number,
                    "text": line[:400],
                })
                if len(matches) >= max_matches:
                    truncated = True
                    break
        if truncated or time.time() > deadline:
            truncated = True
            break
    return {"matches": matches, "truncated": truncated, "max_matches": max_matches}


class Handler(BaseHTTPRequestHandler):
    """只处理这几个接口；其余一律 404。"""

    server_version = "RKH-PcAgent/2.0"

    def log_message(self, fmt, *args):
        sys.stderr.write("[%s] %s\n" % (self.log_date_time_string(), fmt % args))

    def send_json(self, status, payload):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def handle_one(self, method):
        parsed = urlparse(self.path)
        route = parsed.path.rstrip("/")
        query = parse_qs(parsed.query)
        token = self.headers.get("X-RKH-Token", "")

        try:
            require_read(token)
            if method == "GET":
                if route == "/api/v1/pc/ping":
                    self.send_json(200, do_ping())
                elif route == "/api/v1/pc/ls":
                    self.send_json(200, do_ls(query))
                elif route == "/api/v1/pc/read":
                    self.send_json(200, do_read(query))
                elif route == "/api/v1/pc/grep":
                    self.send_json(200, do_grep(query))
                else:
                    raise ApiError(404, "not_found", "unknown route: " + route)
            else:
                length = int(self.headers.get("Content-Length") or 0)
                if length <= 0 or length > MAX_BODY_BYTES:
                    raise ApiError(400, "invalid", "invalid body length")
                raw = self.rfile.read(length)
                try:
                    payload = json.loads(raw.decode("utf-8"))
                except (UnicodeDecodeError, json.JSONDecodeError):
                    raise ApiError(400, "invalid", "body must be UTF-8 JSON")
                if route == "/api/v1/pc/write":
                    self.send_json(200, do_write(payload, token))
                elif route == "/api/v1/pc/run":
                    self.send_json(200, do_run(payload, token))
                else:
                    raise ApiError(404, "not_found", "unknown route: " + route)
        except ApiError as exc:
            self.send_json(exc.status, {"error": exc.message, "code": exc.code})
        except Exception as exc:  # 兜底，避免单个请求打挂脚本
            self.send_json(500, {"error": "internal error: " + repr(exc), "code": "internal"})

    def do_GET(self):
        self.handle_one("GET")

    def do_POST(self):
        self.handle_one("POST")


def local_ip():
    """取本机局域网地址，仅用于启动提示。"""
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect(("8.8.8.8", 80))
        return sock.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        sock.close()


def main():
    parser = argparse.ArgumentParser(description="RKH 电脑通道守护脚本")
    parser.add_argument("--root", required=True, help="允许访问的根目录，例如 D:/work")
    parser.add_argument("--port", type=int, default=8765, help="监听端口，默认 8765")
    parser.add_argument("--token", required=True, help="访问口令，手机端要填同一个")
    parser.add_argument("--host", default="0.0.0.0", help="监听地址，默认所有网卡")
    parser.add_argument("--readonly", action="store_true", help="只读：禁止 write / run")
    args = parser.parse_args()

    root = os.path.realpath(os.path.abspath(args.root))
    if not os.path.isdir(root):
        print("根目录不存在: " + root)
        return 2
    Config.root = root
    Config.write_token = args.token
    Config.readonly = args.readonly

    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print("RKH 电脑通道 v2 已启动")
    print("  根目录: " + root)
    print("  监听  : %s:%d%s" % (args.host, args.port, "（只读）" if args.readonly else ""))
    print("  手机端填: http://%s:%d" % (local_ip(), args.port))
    print("  口令  : 见启动参数 --token")
    print("按 Ctrl+C 退出")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n已停止")
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
