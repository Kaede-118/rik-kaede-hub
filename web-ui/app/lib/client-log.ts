/**
 * 前端错误上报。
 *
 * WebUI 白屏（React Router 的 Oops、未捕获异常、Promise 拒绝）时，用户看不到控制台；
 * 这里统一 POST 到后端 `/api/client-log`，由 Ktor 写 Logcat 和 filesDir/webui-client.log。
 * 排查时浏览器直接打开 `GET /api/client-log` 看最近日志，不用开 F12。
 */
export function reportClientError(kind: string, payload: unknown): void {
  try {
    const body = JSON.stringify({
      kind,
      url: typeof location === "undefined" ? "" : location.href,
      time: new Date().toISOString(),
      payload: serialize(payload),
    });
    // 上报失败不能反过来影响页面，全部吞掉
    void fetch("/api/client-log", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body,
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