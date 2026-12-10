import * as React from "react";

/**
 * 桥（与手机的 SSE 连接）通断状态。
 *
 * 判定规则（与手机端一致）：
 * - 探活窗口 30 秒：连续 2 次探活都没有收到任何事件才判定断开，避免一次抖动就弹提示；
 * - 只在「翻转」时变状态：断开那一刻提示一次，恢复那一刻提示一次；
 * - 恢复时带上「断了多久」，让用户知道这期间漏了多少内容；
 * - 恢复后由调用方拉一次完整快照补齐缺口（增量同步）。
 *
 * 状态放在模块级，不走 React Context：任意位置都能读，也不用层层传 props。
 */
interface BridgeState {
  online: boolean;
  /** 断开的时刻（毫秒）；在线时为 0 */
  downSince: number;
  /** 刚刚恢复时记录断了多久，用于显示「已恢复」提示；null 表示不显示 */
  restoredMs: number | null;
}

let state: BridgeState = { online: true, downSince: 0, restoredMs: null };
const listeners = new Set<() => void>();

function emit() {
  listeners.forEach((listener) => listener());
}

/** 收到任何事件/连接建立：如果之前是断开态，就翻转成已恢复并记下断开时长 */
export function markBridgeAlive() {
  if (state.online) return;
  const downMs = state.downSince > 0 ? Date.now() - state.downSince : 0;
  state = { online: true, downSince: 0, restoredMs: downMs };
  emit();
  // 「已恢复」提示只挂 5 秒，不留常驻
  window.setTimeout(() => {
    if (state.online && state.restoredMs !== null) {
      state = { ...state, restoredMs: null };
      emit();
    }
  }, 5000);
}

/** 连续两次探活失败：判定断开。已经在断开态就不重复通知 */
export function markBridgeDown() {
  if (!state.online) return;
  state = { online: false, downSince: Date.now(), restoredMs: null };
  emit();
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

function getSnapshot() {
  return state;
}

/** 顶部状态条：断开时常驻，恢复后显示 5 秒再消失 */
export function BridgeStatusBanner() {
  const current = React.useSyncExternalStore(subscribe, getSnapshot, getSnapshot);

  if (current.online && current.restoredMs === null) return null;

  const offline = !current.online;
  const seconds = Math.max(Math.round((current.restoredMs ?? 0) / 1000), 1);

  return (
    <div className="pointer-events-none fixed top-3 left-1/2 z-50 -translate-x-1/2">
      <div
        className={
          "rounded-full px-3 py-1.5 text-xs shadow-md " +
          (offline
            ? "bg-destructive/90 text-white"
            : "bg-emerald-600/90 text-white")
        }
      >
        {offline ? "与手机的连接已断开，正在重连…" : "连接已恢复，中断 " + seconds + " 秒"}
      </div>
    </div>
  );
}
