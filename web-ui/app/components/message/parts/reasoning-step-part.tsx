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

export function ReasoningStepPart({ reasoning, collapsedAdaptiveWidth = false, isFirst, isLast }: ReasoningStepPartProps) {
  const loading = reasoning.finishedAt == null;
  const { t } = useTranslation("message");
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const [expandState, setExpandState] = React.useState<ReasoningCardState>(
    ReasoningCardState.Collapsed,
  );
  const contentRef = React.useRef<HTMLDivElement>(null);
  const thinkingTitle = React.useMemo(() => extractThinkingTitle(reasoning.reasoning), [reasoning.reasoning]);
  const showThinkingTitle = loading && thinkingTitle != null;

  React.useEffect(() => {
    if (loading) {
      if (displaySetting?.showThinkingContent) {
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

  const onExpandedChange = (nextExpanded: boolean) => {
    if (loading) {
      setExpandState(nextExpanded ? ReasoningCardState.Expanded : ReasoningCardState.Preview);
      return;
    }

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

  return (
    <div data-part="reasoning" data-reasoning-loading={loading || undefined}>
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
          <span className="text-foreground text-xs font-medium">
            {showThinkingTitle
              ? thinkingTitle
              : duration !== null
                // 整数秒：小数位每秒都在变，看起来抖
        ? t("message_parts.thinking_seconds", { seconds: Math.round(duration) })
                : t("message_parts.deep_thinking")}
          </span>
        }
        extra={
          showThinkingTitle && duration !== null
            ? <span className="text-muted-foreground text-xs">{Math.round(duration)}s</span>
            : undefined
        }
        contentVisible={expandState !== ReasoningCardState.Collapsed}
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
