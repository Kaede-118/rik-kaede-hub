import * as React from "react";

/**
 * 流式 Markdown 的按耗时节流。
 *
 * 记录「上一次提交后到下一次允许更新」的时间点：耗时 T 的渲染，
 * 下次更新至少等 T × 2（上限见 MAX_WAIT）。短段落几乎跟手，长段落自动降频，
 * 期间陆续到达的内容只保留最新一份。
 *
 * 与旧实现的关键差别（旧版会让输出严重落后）：
 * - 定时器**只保留一个，且不因新内容到达而被重置**。旧版每个 chunk 都
 *   clearTimeout 再重排，140 tok/s 时 chunk 间隔约 7ms、算出的延迟却有几十毫秒，
 *   定时器永远等不到触发，画面会一直停在最早的一小段，直到流结束才追平。
 * - 定时器到点时读取 ref 里的**最新内容**再提交，因此高 token 速率下也能持续出字。
 * - 卸载时清理挂起的定时器，避免对已卸载组件 setState。
 *
 * @param content 原始正文
 * @param enable 是否启用节流（流式时为 true；生成结束后直接返回原文）
 */
export function useThrottleMarkdownRender(content: string, enable: boolean): string {
  /** 两次更新的最长间隔，避免极慢渲染时完全不刷新；300ms 是视觉上还能接受的滞后上限 */
  const MAX_WAIT = 300;
  /** 上次渲染耗时的倍数 */
  const TIME_CONSUMING_RATE = 2;

  /** 最新到达的内容：定时器到点时读它，而不是闭包里捕获的旧值 */
  const contentRef = React.useRef(content);
  contentRef.current = content;
  /** 已经提交出去的内容，用来跳过没有新内容的空转 */
  const outputRef = React.useRef(content);
  /** 本次渲染开始的时间点（performance.now），0 表示还没测过 */
  const startRef = React.useRef(0);
  /** 下一次允许提交的时间点 */
  const deadlineRef = React.useRef(0);
  /** 挂起的定时器 id */
  const timerRef = React.useRef<number | null>(null);

  const [output, setOutput] = React.useState(content);

  // 每次提交后，按「本次渲染耗时」算出下次最早可以更新的时间点
  React.useEffect(() => {
    if (typeof performance === "undefined") return;
    const now = performance.now();
    const cost = startRef.current > 0 ? now - startRef.current : 0;
    deadlineRef.current = now + Math.min(MAX_WAIT, cost * TIME_CONSUMING_RATE);
  }, [output]);

  React.useEffect(() => {
    if (!enable) {
      // 生成结束：不再节流，直接跟上原文
      if (outputRef.current !== content) {
        outputRef.current = content;
        setOutput(content);
      }
      return;
    }
    // 已经有定时器就让它自己到点：这里绝不能清理它，否则高 token 速率下
    // 定时器会被每个 chunk 重置，输出永远追不上。
    if (timerRef.current !== null) return;
    const now = typeof performance === "undefined" ? 0 : performance.now();
    const wait = Math.max(0, deadlineRef.current - now);
    timerRef.current = window.setTimeout(() => {
      timerRef.current = null;
      const latest = contentRef.current;
      // 内容没变就不用再渲染一次
      if (latest === outputRef.current) return;
      startRef.current = typeof performance === "undefined" ? 0 : performance.now();
      outputRef.current = latest;
      setOutput(latest);
    }, wait);
  }, [content, enable]);

  // 卸载时清掉挂起的定时器
  React.useEffect(() => {
    return () => {
      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current);
        timerRef.current = null;
      }
    };
  }, []);

  return enable ? output : content;
}