/**
 * 前端错误上报 + 本地缓冲。
 *
 * WebUI 白屏（React Router 的 Oops、未捕获异常、Promise 拒绝）时，用户看不到控制台；
 * 这里统一 POST 到后端 `/api/client-log`，由 Ktor 写 Logcat 和 filesDir/webui-client.log。
 * 排查时浏览器直接打开 `GET /api/client-log` 看最近日志，不用开 F12。
 *
 * 另外在 localStorage 里留一份环形缓冲（最多 [LOCAL_LIMIT] 条）：
 * 崩溃后页面会被错误边界替换，但只要页面没刷新，缓冲就还在，
 * 右下角的「复制报错」按钮就能把最近的几条直接复制出来发给别人看。
 */
const STORAGE_KEY = "rikkahub.client-log.v1";
const LOCAL_LIMIT = 20;

export interface ClientLogEntry {
  kind: string;
  url: string;
  time: string;
  payload: unknown;
}

/** 读本地缓冲（解析失败当作空） */
export function readClientLogs(): ClientLogEntry[] {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as ClientLogEntry[]) : [];
  } catch {
    return [];
  }
}

/** 把条目追加进环形缓冲，返回最新列表 */
function appendLocal(entry: ClientLogEntry): void {
  try {
    const next = [...readClientLogs(), entry].slice(-LOCAL_LIMIT);
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // 存储满/被禁用都不影响页面
  }
}

/** 清空本地缓冲 */
export function clearClientLogs(): void {
  try {
    window.localStorage.removeItem(STORAGE_KEY);
  } catch {
    // 忽略
  }
}

/** 本地缓冲的纯文本形态，便于一键复制 */
export function formatClientLogs(entries: ClientLogEntry[] = readClientLogs()): string {
  if (entries.length === 0) return "";
  return entries
    .map((entry) => {
      const payload = entry.payload as { message?: string; stack?: string } | undefined;
      const message =
        typeof payload === "string"
          ? payload
          : (payload?.message ?? JSON.stringify(payload ?? null));
      const stack = payload?.stack ? `\n${payload.stack}` : "";
      return `---- ${entry.time} [${entry.kind}] ${entry.url}\n${message}${stack}`;
    })
    .join("\n");
}

export function reportClientError(kind: string, payload: unknown): void {
  try {
    const entry: ClientLogEntry = {
      kind,
      url: typeof location === "undefined" ? "" : location.href,
      time: new Date().toISOString(),
      payload: serialize(payload),
    };
    appendLocal(entry);
    // 上报失败不能反过来影响页面，全部吞掉
    void fetch("/api/client-log", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(entry),
    }).catch(() => {});
  } catch {
    // 忽略：上报本身不允许再抛错
  }
}

/** 把 Error / 任意值转成可读文本 */
function serialize(value: unknown): unknown {
  if (value instanceof Error) {
    return { name: value.name, message: value.message, stack: value.stack };
  }
  if (typeof value === "string" || typeof value === "number" || typeof value === "boolean") {
    return value;
  }
  try {
    return JSON.parse(JSON.stringify(value));
  } catch {
    return String(value);
  }
}
