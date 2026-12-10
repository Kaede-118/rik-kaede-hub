import * as React from "react";

/**
 * WebUI 本地偏好。
 *
 * 这些是浏览器侧的实验/调试开关，只存 `localStorage`，不同步到手机端设置
 * （手机端的 `Settings.displaySetting` 由 Kotlin 管理，改它要动 DTO 和数据库）。
 * 改完立刻生效、不需要重启 App。
 *
 * 用 `useSyncExternalStore` 订阅：多个组件读同一份状态，
 * 任一组件切换后其它组件（比如 Markdown 渲染器）会同步刷新。
 */

const STORAGE_PREFIX = "rkhu-pref:";

/** 全部本地偏好项 */
export interface WebuiPrefs {
  /**
   * 流式尾块用「模糊纯文本」占位，排版完成后解模糊淡入。
   *
   * - 开启：正在写的最后一段以模糊文字呈现（知道有内容在流，但看不清细节），
   *   等它写完并解析成 Markdown 后，从模糊过渡到清晰；
   * - 关闭：退回原来的行为 —— 尾块完全不渲染，写完才一次性出现。
   */
  streamingTailBlur: boolean;
}

/**
 * 默认值：尾块模糊预览**关闭**。
 *
 * 实测这个方案不可用：blur 滤镜叠在每 50ms 就变一次的文字上，
 * 每次 chunk 都要重绘整块（还带 mask-image 渐变），主线程被拖住，
 * 首字能延迟五六秒。关掉之后退回「尾块完全不渲染」的旧行为。
 * 开关保留着，等以后想到更便宜的表现方式再在这里换实现。
 */
const DEFAULTS: WebuiPrefs = {
  streamingTailBlur: false,
};

let current: WebuiPrefs = { ...DEFAULTS };
let initialized = false;
const listeners = new Set<() => void>();

/** 从 localStorage 读取全部偏好，坏值一律退回默认 */
function readFromStorage(): WebuiPrefs {
  if (typeof window === "undefined") return { ...DEFAULTS };
  const next: WebuiPrefs = { ...DEFAULTS };
  for (const key of Object.keys(DEFAULTS) as Array<keyof WebuiPrefs>) {
    try {
      const raw = window.localStorage.getItem(STORAGE_PREFIX + key);
      if (raw === null) continue;
      const parsed = JSON.parse(raw);
      if (typeof parsed === "boolean") next[key] = parsed;
    } catch {
      // 存储被禁用或值损坏：保持默认
    }
  }
  return next;
}

/** 首次访问时才读 localStorage，避免模块加载期访问 window */
function ensureInitialized() {
  if (initialized) return;
  current = readFromStorage();
  initialized = true;
}

/** 通知所有订阅者 */
function emit() {
  for (const listener of listeners) listener();
}

/** 读取当前偏好快照（返回稳定引用，只在写入时换新对象） */
export function getWebuiPrefs(): WebuiPrefs {
  ensureInitialized();
  return current;
}

/** 写入一项偏好并广播 */
export function setWebuiPref<K extends keyof WebuiPrefs>(key: K, value: WebuiPrefs[K]) {
  ensureInitialized();
  current = { ...current, [key]: value };
  try {
    window.localStorage.setItem(STORAGE_PREFIX + key, JSON.stringify(value));
  } catch {
    // 无痕模式等场景写不进去，本次会话内仍然生效
  }
  emit();
}

/** 重置全部偏好为默认值 */
export function resetWebuiPrefs() {
  ensureInitialized();
  current = { ...DEFAULTS };
  try {
    for (const key of Object.keys(DEFAULTS)) {
      window.localStorage.removeItem(STORAGE_PREFIX + key);
    }
  } catch {
    // 忽略
  }
  emit();
}

/** 订阅全部偏好（组件里用这个） */
export function useWebuiPrefs(): WebuiPrefs {
  return React.useSyncExternalStore(
    (callback) => {
      listeners.add(callback);
      return () => listeners.delete(callback);
    },
    getWebuiPrefs,
    () => DEFAULTS,
  );
}
