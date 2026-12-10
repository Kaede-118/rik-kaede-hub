import * as React from "react";
import { ChevronDown, ChevronRight, Brain } from "lucide-react";
import { holdConversationScroll } from "~/components/extended/conversation";
import Markdown from "~/components/markdown/markdown";
import Think from "~/assets/think.svg?react";

interface ReasoningPartProps {
  reasoning: string;
  isFinished?: boolean;
}

/** 折叠态的一行预览：首行停 2 秒，之后每 0.5 秒推进，思考结束回到第一行 */
const PREVIEW_FIRST_DELAY_MS = 2000;
const PREVIEW_STEP_MS = 500;

export function ReasoningPart({ reasoning, isFinished = true }: ReasoningPartProps) {
  const [expanded, setExpanded] = React.useState(false);
  const [previewIndex, setPreviewIndex] = React.useState(0);

  // 预览行按换行切分；用 ref 存最新值，定时器不能因为行数变化而重启，
  // 否则每一行新增都会把下标打回 0，看起来永远停在第一行。
  const lines = React.useMemo(
    () => reasoning.split("\n").map((line) => line.trim()).filter(Boolean),
    [reasoning],
  );
  const linesRef = React.useRef(lines);
  linesRef.current = lines;

  React.useEffect(() => {
    if (isFinished || linesRef.current.length === 0) {
      setPreviewIndex(0);
      return;
    }
    setPreviewIndex(0);
    let index = 0;
    const firstTimer = window.setTimeout(() => {
      index = (index + 1) % linesRef.current.length;
      setPreviewIndex(index);
    }, PREVIEW_FIRST_DELAY_MS);
    const stepTimer = window.setInterval(() => {
      index = (index + 1) % linesRef.current.length;
      setPreviewIndex(index);
    }, PREVIEW_STEP_MS);
    return () => {
      window.clearTimeout(firstTimer);
      window.clearInterval(stepTimer);
    };
  }, [isFinished]);

  if (!reasoning) return null;

  const previewLine = lines[previewIndex];

  return (
    <div className="rounded-md border border-muted bg-muted/30">
      <button
        type="button"
        className="flex w-full items-center gap-2 px-3 py-2 text-left text-sm text-muted-foreground hover:bg-muted/50"
        onClick={() => {
          // 展开会让内容变高，先让滚动容器别自动贴底，避免「向上展开」的观感
          holdConversationScroll();
          setExpanded(!expanded);
        }}
      >
        {expanded ? <ChevronDown className="h-4 w-4" /> : <ChevronRight className="h-4 w-4" />}
        <Think className="h-4 w-4" />
        {/* 两行：第一行状态，第二行预览（单行截断），折叠时不再空白一片 */}
        <span className="flex min-w-0 flex-1 flex-col">
          <span>{isFinished ? "Thinking" : "Thinking..."}</span>
          {!expanded && previewLine ? (
            <span className="truncate text-xs text-muted-foreground/70">{previewLine}</span>
          ) : null}
        </span>
      </button>
      {expanded && (
        <div className="border-t border-muted px-3 py-2 text-sm text-muted-foreground">
          <Markdown content={reasoning} />
        </div>
      )}
    </div>
  );
}
