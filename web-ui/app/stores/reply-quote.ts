import * as React from "react";

import type { MessageDto, ReplyRef } from "~/types";

/**
 * WebUI 侧「待发送的引用」。
 *
 * 右键菜单在消息组件里、发送在输入区组件里，两者不是同一棵子树，
 * 用 Context 会把整段列表都变成订阅者（之前 chain-of-thought 就是这么把渲染拖慢的），
 * 所以放模块级：只有真正读它的两个组件会订阅。
 */

let current: MessageDto | null = null;
const listeners = new Set<() => void>();

/** 设置或清空待引用消息 */
export function setQuoteTarget(message: MessageDto | null) {
  current = message;
  for (const listener of listeners) listener();
}

/** 同步读取当前待引用消息（发送时用） */
export function getQuoteTarget(): MessageDto | null {
  return current;
}

/** 读取待引用消息（引用条与发送都用它） */
export function useQuoteTarget(): MessageDto | null {
  return React.useSyncExternalStore(
    (callback) => {
      listeners.add(callback);
      return () => listeners.delete(callback);
    },
    () => current,
    () => null,
  );
}

/** 从消息里取 40 字摘要，作为引用卡片与请求标记里的预览 */
export function buildReplyRef(message: MessageDto): ReplyRef {
  const text = message.parts
    .filter((part) => part.type === "text")
    .map((part) => (part as { text: string }).text)
    .join(" ")
    .trim();
  return {
    messageId: message.id,
    // 预览：剥掉 emoji 占位符、压掉换行与连续空白再截断，
    // 否则第一行是 [emoji:xx] 时预览里只剩一个贴纸占位符。
    preview: text.replace(/\[emoji:[^\]]*\]/g, "").replace(/\s+/g, " ").trim().slice(0, 40),
    // Kotlin 的 MessageRole 带 @SerialName("assistant")，序列化名是**小写**；
    // 但后端 toDto() 用 role.name 输出成大写（ASSISTANT），前端拿到的就是大写。
    // 这里必须转回小写，否则后端枚举解析失败、整条消息 500。
    role: message.role.toLowerCase(),
    seq: 0,
  };
}
