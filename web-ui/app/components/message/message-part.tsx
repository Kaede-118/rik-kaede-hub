import * as React from "react";
import { useTranslation } from "react-i18next";

import type { ReasoningPart, ToolPart, UIMessagePart } from "~/types";

import { ChainOfThought } from "./chain-of-thought";
import { EmojiImage } from "./emoji-image";
import { AudioPart } from "./parts/audio-part";
import { DocumentPart } from "./parts/document-part";
import { ImagePart } from "./parts/image-part";
import { ReasoningPart as ReasoningFallbackPart } from "./parts/reasoning-part";
import { ReasoningStepPart } from "./parts/reasoning-step-part";
import { TextPart } from "./parts/text-part";
import { ToolPart as ToolStepPart } from "./parts/tool-part";
import { VideoPart } from "./parts/video-part";

type ThinkingStep =
  | {
      type: "reasoning";
      reasoning: ReasoningPart;
    }
  | {
      type: "tool";
      tool: ToolPart;
    };

/** 正文里可以直接渲染的“表情”伪 part（由 chat-message 按占位符切出来） */
export type EmojiRenderPart = { type: "emoji"; name: string };

/** 消息渲染时能出现的最小单元：真实 part 或表情伪 part */
export type RenderPart = UIMessagePart | EmojiRenderPart;

type MessagePartBlock =
  | {
      type: "thinking";
      steps: ThinkingStep[];
    }
  | {
      type: "content";
      part: RenderPart;
      index: number;
    };

export function groupMessageParts(parts: RenderPart[]): MessagePartBlock[] {
  const result: MessagePartBlock[] = [];
  let currentThinkingSteps: ThinkingStep[] = [];

  const flushThinkingSteps = () => {
    if (currentThinkingSteps.length === 0) return;
    result.push({ type: "thinking", steps: currentThinkingSteps });
    currentThinkingSteps = [];
  };

  parts.forEach((part, index) => {
    if (part.type === "reasoning") {
      currentThinkingSteps.push({ type: "reasoning", reasoning: part });
      return;
    }

    if (part.type === "tool") {
      currentThinkingSteps.push({ type: "tool", tool: part });
      return;
    }

    flushThinkingSteps();
    result.push({ type: "content", part, index });
  });

  flushThinkingSteps();
  return result;
}

interface MessagePartsProps {
  parts: RenderPart[];
  loading?: boolean;
  onToolApproval?: (toolCallId: string, approved: boolean, reason: string, answer?: string) => void | Promise<void>;
  onClickCitation?: (id: string) => void;
  /**
   * 给每个正文块套一层容器（例如气泡）。
   * 手机端是「一段正文一个气泡」，Web 用这个钩子对齐；返回 null 表示该块不套（如表情图）。
   */
  wrapContent?: (rendered: React.ReactNode, part: RenderPart) => React.ReactNode;
}

export function renderContentPart(
  part: RenderPart,
  t: (key: string, options?: Record<string, unknown>) => string,
  loading?: boolean,
  onClickCitation?: (id: string) => void,
) {
  if (part.type === "emoji") {
    return <EmojiImage name={part.name} />;
  }
  switch (part.type) {
    case "text":
      return <TextPart text={part.text} isAnimating={loading} onClickCitation={onClickCitation} />;
    case "image":
      return <ImagePart url={part.url} />;
    case "video":
      return <VideoPart url={part.url} />;
    case "audio":
      return <AudioPart url={part.url} />;
    case "document":
      return <DocumentPart url={part.url} fileName={part.fileName} mime={part.mime} />;
    case "reasoning":
      return (
        <ReasoningFallbackPart reasoning={part.reasoning} isFinished={part.finishedAt != null} />
      );
    case "tool":
      return (
        <div className="text-xs text-muted-foreground">{t("message_parts.tool_step_hint")}</div>
      );
  }
}

export const MessageParts = React.memo(({
  parts,
  loading = false,
  onToolApproval,
  onClickCitation,
  wrapContent,
}: MessagePartsProps) => {
  const { t } = useTranslation("message");
  const groupedParts = React.useMemo(() => groupMessageParts(parts), [parts]);

  return (
    <>
      {groupedParts.map((block, blockIndex) => {
        if (block.type === "thinking") {
          if (block.steps.length === 0) return null;

          const isReasoningOnlyBlock = block.steps.every((step) => step.type === "reasoning");
          const hasLoadingReasoning = block.steps.some(
            (step) => step.type === "reasoning" && step.reasoning.finishedAt == null,
          );
          const enableAdaptiveWidth = isReasoningOnlyBlock && !hasLoadingReasoning;

          return (
            <ChainOfThought
              key={`thinking-${blockIndex}`}
              className="my-1"
              // 卡片恒全宽，窄/全宽交给里面的思考块自己判断（与移动端一致），
              // 卡片再自适应收缩会变成「半屏的半屏」
              collapsedAdaptiveWidth={false}
              collapseLabel={t("message_parts.collapse_thinking")}
              showMoreLabel={(hiddenCount) =>
                t("message_parts.expand_thinking_steps", { count: hiddenCount })
              }
              steps={block.steps}
              // 稳定 key：折叠时只渲染最后两条，按下标当 key 会把同一个组件实例复用成别的步骤
              // （思考块 ↔ 工具条），React 就会在同一个实例上看到不同的 hook 序列 → #310
              getStepKey={(step, stepIndex) =>
                step.type === "reasoning"
                  ? `reasoning-${step.reasoning.createdAt ?? stepIndex}`
                  : `tool-${step.tool.toolCallId || stepIndex}`
              }
              renderStep={(step, stepIndex, { isFirst, isLast }) => {
                if (step.type === "reasoning") {
                  const stepKey = step.reasoning.createdAt ?? `${blockIndex}-${stepIndex}`;
                  return (
                    <ReasoningStepPart
                      key={stepKey}
                      reasoning={step.reasoning}
                      collapsedAdaptiveWidth={enableAdaptiveWidth}
                      // 批次里夹着工具就是工具流：外层全宽，思考块恒全宽
                      inToolStream={!isReasoningOnlyBlock}
                      isFirst={isFirst}
                      isLast={isLast}
                    />
                  );
                }

                const stepKey = step.tool.toolCallId || `${blockIndex}-${stepIndex}`;
                return (
                  <ToolStepPart
                    key={stepKey}
                    tool={step.tool}
                    loading={loading && step.tool.output.length === 0}
                    onToolApproval={onToolApproval}
                    isFirst={isFirst}
                    isLast={isLast}
                  />
                );
              }}
            />
          );
        }

        const rendered = renderContentPart(block.part, t, loading, onClickCitation);
        return (
          <React.Fragment key={`content-${block.index}`}>
            {wrapContent ? wrapContent(rendered, block.part) : rendered}
          </React.Fragment>
        );
      })}
    </>
  );
});

interface MessagePartProps {
  part: UIMessagePart;
  loading?: boolean;
  onToolApproval?: (toolCallId: string, approved: boolean, reason: string, answer?: string) => void | Promise<void>;
  onClickCitation?: (id: string) => void;
}

export function MessagePart({ part, loading, onToolApproval, onClickCitation }: MessagePartProps) {
  return (
    <MessageParts
      parts={[part]}
      loading={loading}
      onToolApproval={onToolApproval}
      onClickCitation={onClickCitation}
    />
  );
}
