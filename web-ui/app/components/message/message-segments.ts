import type { MessageDto, ReasoningPart, ToolPart, UIMessagePart } from "~/types";

import { hasEmojiPlaceholder, parseEmojiSegments } from "~/lib/emoji";

/** 思考步骤（与 message-part.tsx 里的结构一致） */
export type ThinkingStep =
  | { type: "reasoning"; reasoning: ReasoningPart }
  | { type: "tool"; tool: ToolPart };

/**
 * 消息的视觉分段：一段正文 / 一个折叠的工具组 / 一个表情。
 *
 * SNS 式渲染每个正文段单独成块（头像 + 名字 + 时间 + 气泡），
 * 连续的工具调用合并成一个可展开的一行摘要。
 */
export type MessageSegment =
  | { kind: "text"; part: UIMessagePart; timestamp?: number }
  | { kind: "emoji"; name: string; timestamp?: number }
  | { kind: "tools"; steps: ThinkingStep[] };

/** 把一条消息按「正文 / 工具」切成渲染段 */
export function buildMessageSegments(
  message: MessageDto,
  knownEmojiNames?: Set<string>,
): MessageSegment[] {
  const parts = message.parts;
  const timestamps = message.partTimestamps ?? [];
  const segments: MessageSegment[] = [];
  let pendingTools: ThinkingStep[] = [];

  const flushTools = () => {
    if (pendingTools.length > 0) {
      segments.push({ kind: "tools", steps: pendingTools });
      pendingTools = [];
    }
  };

  parts.forEach((part, index) => {
    const timestamp = timestamps[index] || undefined;

    if (part.type === "reasoning") {
      pendingTools.push({ type: "reasoning", reasoning: part });
      return;
    }
    if (part.type === "tool") {
      pendingTools.push({ type: "tool", tool: part });
      return;
    }

    flushTools();

    if (part.type === "text" && hasEmojiPlaceholder(part.text, knownEmojiNames)) {
      for (const segment of parseEmojiSegments(part.text, knownEmojiNames)) {
        if (segment.type === "emoji") {
          segments.push({ kind: "emoji", name: segment.name, timestamp });
        } else if (segment.text.trim() !== "") {
          segments.push({ kind: "text", part: { ...part, text: segment.text }, timestamp });
        }
      }
      return;
    }

    segments.push({ kind: "text", part, timestamp });
  });

  flushTools();
  return segments;
}
