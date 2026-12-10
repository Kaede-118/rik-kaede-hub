# 中转站 · 两端直传（LocalSend 式）

手机 ↔ 电脑对等直传，自动落到两边的下载目录，不进对话、不烧 token。

## 电脑端

两种形态，**常驻推荐 headless**：

```powershell
# 常驻（实测 24.0 MB RSS / 14.7 MB 私有内存，和 LocalSend 持平）
python peer.py --port 8081 --token 1234 --watch "$env:USERPROFILE\Desktop\发送到手机" --notify

# 需要窗口时再开（端口被常驻占用时会自动只当界面用）
python app.py --port 8081 --token 1234
```

- `--notify`：收到文件弹 Windows toast。库是**懒加载**的，常驻时不占内存。
- `--watch`：把文件丢进放置目录就自动发给手机，发完挪到 `.done/`。
- 窗口版：传输记录、发送文件/文字、打开 Downloads、监听开关、托盘（关窗收进托盘）、右键菜单里有开机自启。

可选依赖（只有托盘与 toast 需要，装了才启用）：

```powershell
python -m pip install -i https://pypi.tuna.tsinghua.edu.cn/simple pystray pillow windows-toasts
```

## 手机端

- 分享面板里选 **「发送到电脑」**：选中文件直接传，不注入会话。
- App 里 **中转站**：聊天窗样式，左右气泡；底栏拍照 / 图片 / 文件 / 文字。
- 右上角 **「电脑」**：填电脑地址（可留空，会自动扫内网 8081 并缓存上次可用地址）。
- 接收：电脑端 `POST /api/transfer/upload` → 落 `Download/`，重名加 `(1)(2)`。

## 接口（两端同构）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/transfer/upload?name=` | 原始字节流，落下载目录 |
| POST | `/api/transfer/text` | `{"text": "...", "from": "..."}` |
| GET | `/api/transfer/list` / `download` / `records` | 列表 / 下载 / 记录 |
| DELETE | `/api/transfer?name=` | 删文件 |
| POST | `/api/peer/hello` | 手机报到，电脑据此刷新地址 |
| GET | `/api/peer/status` | 探活，内网扫描用它认人 |

## 状态

- [x] 手机侧接口 + 分享入口 + 中转站聊天窗
- [x] 电脑侧 headless + 窗口 + 托盘 + toast + 开机自启
- [x] 内网扫描与地址缓存
- [ ] 大文件分块与断点续传
- [ ] 通知栏传输进度（手机侧）
