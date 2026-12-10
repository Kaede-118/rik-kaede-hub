import * as React from "react";
import { Sparkles } from "lucide-react";
import { useTranslation } from "react-i18next";

import Markdown from "~/components/markdown/markdown";
import type { ReasoningPart as UIReasoningPart } from "~/types";
import Think from "~/assets/think.svg?react";
import { extractThinkingTitle, serverNow } from "~/lib/utils";

import { useSettingsStore } from "~/stores";

import { ControlledChainOfThoughtStep } from "../chain-of-thought";

interface ReasoningStepPartProps {
  reasoning: UIReasoningPart;
  collapsedAdaptiveWidth?: boolean;
  /**
   * 这个思考块是否夹在「工具流」批次里（与移动端同一条规则）。
   *
   * 在工具流里时外层卡片本身已经全宽，思考块跟着全宽、折叠也不回半宽；
   * 独立成一个思考块时，思考进行中与工具条等宽（全宽），结束后才收回半宽。
   */
  inToolStream?: boolean;
  isFirst?: boolean;
  isLast?: boolean;
}

enum ReasoningCardState {
  Collapsed = "collapsed",
  Preview = "preview",
  Expanded = "expanded",
}

function formatDuration(createdAt?: string, finishedAt?: string | null): number | null {
  if (!createdAt) return null;

  const start = Date.parse(createdAt);
  if (Number.isNaN(start)) return null;

  const end = finishedAt ? Date.parse(finishedAt) : serverNow();
  if (Number.isNaN(end)) return null;

  const seconds = Math.max((end - start) / 1000, 0);
  if (seconds <= 0) return null;

  return Math.round(seconds * 10) / 10;
}

export function ReasoningStepPart({
  reasoning,
  collapsedAdaptiveWidth = false,
  inToolStream = false,
  isFirst,
  isLast,
}: ReasoningStepPartProps) {
  const loading = reasoning.finishedAt == null;
  const { t } = useTranslation("message");
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const [expandState, setExpandState] = React.useState<ReasoningCardState>(
    ReasoningCardState.Collapsed,
  );
  // 记录「本轮生成中用户主动收起过思考块」。
  // 生成期间每个 chunk 都会让下面的 effect 重跑，若不加这个标记，
  // 用户刚收起的内容会被自动升回 Preview，看起来像「收不干净」。
  const userCollapsedRef = React.useRef(false);
  const contentRef = React.useRef<HTMLDivElement>(null);
  const thinkingTitle = React.useMemo(() => extractThinkingTitle(reasoning.reasoning), [reasoning.reasoning]);
  const showThinkingTitle = loading && thinkingTitle != null;

  React.useEffect(() => {
    if (loading) {
      // 只有用户没主动收起时才自动展开成预览；用户收起后必须保持真正的折叠，
      // 否则收起动作会被下一个 chunk 抹掉。
      if (displaySetting?.showThinkingContent && !userCollapsedRef.current) {
        setExpandState((state) =>
          state === ReasoningCardState.Collapsed ? ReasoningCardState.Preview : state,
        );
      }
      return;
    }

    setExpandState((state) => {
      if (state === ReasoningCardState.Collapsed) return state;
      return (displaySetting?.autoCloseThinking ?? true)
        ? ReasoningCardState.Collapsed
        : ReasoningCardState.Expanded;
    });
  }, [loading, reasoning.reasoning, displaySetting?.showThinkingContent, displaySetting?.autoCloseThinking]);

  React.useEffect(() => {
    if (loading && expandState === ReasoningCardState.Preview && contentRef.current) {
      contentRef.current.scrollTop = contentRef.current.scrollHeight;
    }
  }, [loading, expandState, reasoning.reasoning]);

  // 生成结束后清掉「主动收起」标记，让下一轮生成恢复自动预览
  React.useEffect(() => {
    if (!loading) userCollapsedRef.current = false;
  }, [loading]);

  const onExpandedChange = (nextExpanded: boolean) => {
    // 生成中收起也要真正卸载内容。
    // 原来 loading 时只降到 Preview，会留下 96px 高的滚动预览，
    // 于是「收起来」之后底部还在继续渲染新到的思考文本 —— 表现为收不干净。
    userCollapsedRef.current = loading && !nextExpanded;
    setExpandState(nextExpanded ? ReasoningCardState.Expanded : ReasoningCardState.Collapsed);
  };

  // 多步工具调用时 finishedAt 会在第一步就写上，生成中必须忽略它、改用当前时间，
  // 否则时长会停在某个值上、还来回跳
  const durationEnd = loading ? undefined : reasoning.finishedAt;
  const [duration, setDuration] = React.useState<number | null>(
    () => formatDuration(reasoning.createdAt, durationEnd),
  );

  React.useEffect(() => {
    setDuration(formatDuration(reasoning.createdAt, durationEnd));
    if (!loading) return;
    const id = setInterval(() => {
      setDuration(formatDuration(reasoning.createdAt, undefined));
    }, 250);
    return () => clearInterval(id);
  }, [loading, reasoning.createdAt, durationEnd]);

  const preview = expandState === ReasoningCardState.Preview;
  // 宽度按「所处容器」判：
  // - 在工具流批次里：外层已经全宽，这里恒全宽，折叠也不回半宽；
  // - 独立思考块：思考进行中与工具条等宽（全宽），结束后收回半宽；
  // - 展开态一律全宽。
  const expanded = expandState === ReasoningCardState.Expanded;
  const fullWidth = expanded || inToolStream || loading;

  // 折叠态的一行预览（与手机端同款）：首行停 2 秒，之后每 0.5 秒推进一行，
  // 思考结束回到第一行。行数用 ref 拿最新值，定时器不能因行数变化重启，
  // 否则每新增一行都会把下标打回 0，看起来永远停在第一行。
  const previewLines = React.useMemo(
    () =>
      reasoning.reasoning
        .split("\n")
        .map((line) => line.trim())
        .filter(Boolean),
    [reasoning.reasoning],
  );
  const previewLinesRef = React.useRef(previewLines);
  previewLinesRef.current = previewLines;
  const [previewIndex, setPreviewIndex] = React.useState(0);

  React.useEffect(() => {
    setPreviewIndex(0);
    if (!loading) return;
    // 不能因为「当前只有一行」就不启动定时器：流式刚开始往往只有一行，
    // 之后才不断换行，提前 return 会让预览永远停在第一行（手机上没这个判断）。
    let index = 0;
    const advance = () => {
      const size = previewLinesRef.current.length;
      if (size <= 1) return;
      index = (index + 1) % size;
      setPreviewIndex(index);
    };
    const firstTimer = window.setTimeout(advance, 2000);
    const stepTimer = window.setInterval(advance, 500);
    return () => {
      window.clearTimeout(firstTimer);
      window.clearInterval(stepTimer);
    };
  }, [loading]);

  const contentVisible = expandState !== ReasoningCardState.Collapsed;
  const previewLine = previewLines.length > 0 ? previewLines[previewIndex % previewLines.length] : "";
  const titleText = showThinkingTitle
    ? thinkingTitle
    : duration !== null
      ? t("message_parts.thinking_seconds", { seconds: Math.round(duration) })
      : t("message_parts.deep_thinking");

  return (
    <div
      data-part="reasoning"
      data-reasoning-loading={loading || undefined}
      className={fullWidth ? "w-full" : "w-1/2"}
    >
      <ControlledChainOfThoughtStep
        expanded={expandState === ReasoningCardState.Expanded}
        onExpandedChange={onExpandedChange}
        collapsedAdaptiveWidth={collapsedAdaptiveWidth}
        isFirst={isFirst}
        isLast={isLast}
        icon={
          loading ? (
            <Sparkles className="h-4 w-4 animate-pulse text-primary" />
          ) : (
            <Think className="h-4 w-4 text-primary" />
          )
        }
        label={
          <span className="flex min-w-0 flex-col">
            {/* 整数秒：小数位每秒都在变，看起来抖 */}
            <span className="text-foreground text-xs font-medium">{titleText}</span>
            {/* 折叠时补一行预览，不再是一片空白 */}
            {!contentVisible && previewLine ? (
              <span className="text-muted-foreground/70 truncate text-[11px]">{previewLine}</span>
            ) : null}
          </span>
        }
        extra={
          showThinkingTitle && duration !== null
            ? <span className="text-muted-foreground text-xs">{Math.round(duration)}s</span>
            : undefined
        }
        contentVisible={contentVisible}
      >
        <div
          ref={contentRef}
          className={preview ? "styled-scrollbar relative max-h-24 overflow-y-auto" : undefined}
        >
          <Markdown content={reasoning.reasoning} className="text-xs" isAnimating={loading} />
        </div>
      </ControlledChainOfThoughtStep>
    </div>
  );
}
