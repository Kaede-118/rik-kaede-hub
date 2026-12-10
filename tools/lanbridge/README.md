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
- 窗口界面：
  - 图片记录直接出缩略图，**点一下用系统看图器打开**；文本气泡下面有「复制」按钮。
  - **右键**接管浏览器菜单，给「复制 / 多选 / 打开文件夹 / 另存为… / 删除」；
    复制对图片是复制图片本身（非 PNG 先转 PNG），对其它文件是复制路径；删除走**回收站**。
  - 收到文件/文字时弹托盘气泡；窗口的大小与位置会记进 `state.json`，下次原样打开。

可选依赖（只有托盘与 toast 需要，装了才启用）：

```powershell
python -m pip install -i https://pypi.tuna.tsinghua.edu.cn/simple pystray pillow windows-toasts
```

## 手机端

- 分享面板里选 **「发送到电脑」**：选中文件直接传，不注入会话。
- App 里 **中转站**：聊天窗样式，左右气泡；底栏拍照 / 图片 / 文件 / 文字。
- 右上角 **「电脑」**：填电脑地址（可留空，会自动扫内网 8081 并缓存上次可用地址）。
- 接收：电脑端 `POST /api/transfer/upload` → 落 `Download/`，重名加 `(1)(2)`，
  落盘后会登记进系统媒体库，相册里直接能看到（打开中转站时还会补扫历史文件）。
- 复制：文本气泡底下有「复制」按钮（两端都有），长按菜单里的「复制」对文件是复制路径。

## 接口（两端同构）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/transfer/upload?name=` | 原始字节流，落下载目录 |
| POST | `/api/transfer/text` | `{"text": "...", "from": "..."}` |
| GET | `/api/transfer/list` / `download` / `records` | 列表 / 下载 / 记录 |
| GET | `/api/file?name=` | 电脑端页面预览用：只读接收目录（含 `.done/`），带穿越校验与 1 小时缓存 |
| POST | `/api/open/file` / `/api/open/reveal` | 用系统程序打开 / 在资源管理器里定位（仅本机页面可用） |
| POST | `/api/transfer/delete` | `{"name","id"}`：删文件（回收站）+ 删记录 |
| DELETE | `/api/transfer?name=` | 删文件 |
| POST | `/api/peer/hello` | 手机报到，电脑据此刷新地址 |
| GET | `/api/peer/status` | 探活，内网扫描用它认人 |

## 状态

- [x] 手机侧接口 + 分享入口 + 中转站聊天窗
- [x] 电脑侧 headless + 窗口 + 托盘 + toast + 开机自启
- [x] 内网扫描与地址缓存
- [ ] 大文件分块与断点续传
- [ ] 通知栏传输进度（手机侧）
