import * as React from "react";
import { ChevronDown } from "lucide-react";
import { useTranslation } from "react-i18next";
import type { TFunction } from "i18next";

import { cn } from "~/lib/utils";

import type { ThinkingStep } from "./message-segments";
import { getToolTitle } from "./parts/tool-part";
import { ReasoningStepPart } from "./parts/reasoning-step-part";
import { ToolPart as ToolStepPart } from "./parts/tool-part";

interface MessageToolsRowProps {
  steps: ThinkingStep[];
  loading?: boolean;
  onToolApproval?: (toolCallId: string, approved: boolean, reason: string, answer?: string) => void | Promise<void>;
  /** 初始是否展开（状态按钮点开时用） */
  defaultOpen?: boolean;
  /** 受控跟随：生成中展开看进度，整轮结束折叠成摘要（传 undefined 表示不跟随） */
  autoOpen?: boolean;
}

/** 把连续的思考/工具调用压成一行摘要：思考中 ×2 · 计算器 ×3 · 修改记忆 */
function summarizeSteps(
  steps: ThinkingStep[],
  t: TFunction,
  language: string,
  loading: boolean,
): string {
  let thinking = 0;
  const order: string[] = [];
  const counts = new Map<string, number>();

  for (const step of steps) {
    if (step.type === "reasoning") {
      thinking += 1;
      continue;
    }
    const label = getToolTitle(step.tool.toolName, step.tool.input, t, language);
    if (!counts.has(label)) {
      order.push(label);
      counts.set(label, 0);
    }
    counts.set(label, (counts.get(label) ?? 0) + 1);
  }

  const chips: string[] = [];
  if (thinking > 0) {
    // 已完成的消息写「思考」，只有还在生成时才写「思考中」
    const label = loading
      ? t("tool_part.summary_thinking_active")
      : t("tool_part.summary_thinking");
    chips.push(thinking > 1 ? label + " ×" + thinking : label);
  }
  for (const label of order) {
    const count = counts.get(label) ?? 1;
    chips.push(count > 1 ? label + " ×" + count : label);
  }
  return chips.join(" · ");
}

/**
 * 一批工具调用（SNS 式排版，与手机端一致）。
 *
 * - 单条（一次思考或一次工具）：不包摘要，直接渲染原生卡片，生成中也能看到进度；
 * - 多条连续调用：生成中默认展开原生步骤，整轮结束后折叠成一行摘要；
 *   点摘要可随时展开/收起。
 */
export function MessageToolsRow({
  steps,
  loading,
  onToolApproval,
  defaultOpen = false,
  autoOpen,
}: MessageToolsRowProps) {
  const { t, i18n } = useTranslation("message");
  const [open, setOpen] = React.useState(defaultOpen || Boolean(autoOpen));
  // 生成开始→展开，整轮结束→折叠；用户之后手动点过也以这次自动切换为准
  React.useEffect(() => {
    if (autoOpen === undefined) return;
    setOpen(autoOpen);
  }, [autoOpen]);

  const summary = React.useMemo(
    () => summarizeSteps(steps, t, i18n.language, Boolean(loading)),
    [steps, t, i18n.language, loading],
  );

  if (steps.length === 0) return null;

  /** 单个步骤的原生渲染（思考步骤 / 工具调用 / 服务端工具） */
  const renderStep = (
    step: ThinkingStep,
    index: number,
    isFirst: boolean,
    isLast: boolean,
    // 单条思考块保持自适应宽度；多条摘要展开后整行铺满，才好点
    adaptiveWidth: boolean,
  ) => {
    if (step.type === "reasoning") {
      return (
        <ReasoningStepPart
          collapsedAdaptiveWidth={adaptiveWidth}
          // 这一批里混着工具调用就是「工具流」，思考块恒全宽
          inToolStream={steps.some((item) => item.type !== "reasoning")}
          isFirst={isFirst}
          isLast={isLast}
          key={"reasoning-" + (step.reasoning.createdAt ?? index)}
          reasoning={step.reasoning}
        />
      );
    }
    return (
      <ToolStepPart
        isFirst={isFirst}
        isLast={isLast}
        key={step.tool.toolCallId || "tool-" + index}
        loading={Boolean(loading && step.tool.output.length === 0)}
        onToolApproval={onToolApproval}
        tool={step.tool}
      />
    );
  };

  // 单条：不裹摘要，直接原生
  if (steps.length === 1) {
    return (
      <div className="w-full">
        {steps.map((step, index) => renderStep(step, index, true, true, true))}
      </div>
    );
  }

  return (
    <div className="w-full">
      {/* 与手机端 ChainOfThought 对齐：圆角卡片 + 左侧箭头 + 摘要文字 */}
      <button
        className="flex w-fit max-w-full items-center gap-2 rounded-xl bg-muted/50 px-3 py-1.5 text-left text-xs text-muted-foreground transition-colors hover:bg-muted/70 hover:text-foreground"
        onClick={() => setOpen((value) => !value)}
        type="button"
      >
        <ChevronDown
          className={cn("size-3 shrink-0 transition-transform", open && "rotate-180")}
        />
        <span className="truncate">{summary}</span>
      </button>

      {open ? (
        <div className="mt-1 space-y-1 rounded-xl bg-muted/30 p-2">
          {steps.map((step, index) =>
            renderStep(step, index, index === 0, index === steps.length - 1, false),
          )}
        </div>
      ) : null}
    </div>
  );
}
