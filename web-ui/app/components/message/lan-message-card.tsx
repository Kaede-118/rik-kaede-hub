import * as React from "react";

import { cn } from "~/lib/utils";
import type { ToolPart } from "~/types";

/** 局域网消息卡片里的元数据（工具调用入参） */
interface LanMeta {
  from: string;
  title?: string;
  summary?: string;
  note?: string;
  address?: string;
}

function parseMeta(raw: string): LanMeta {
  try {
    const obj = JSON.parse(raw || "{}") as Record<string, unknown>;
    const pick = (key: string) => {
      const value = obj[key];
      return typeof value === "string" && value.trim() ? value.trim() : undefined;
    };
    return {
      from: pick("from") ?? "unknown",
      title: pick("title"),
      summary: pick("summary"),
      note: pick("note"),
      address: pick("address"),
    };
  } catch {
    return { from: "unknown" };
  }
}

/**
 * 局域网消息卡片（WebUI）。
 *
 * 外部通过 POST /api/messages/lan 推来的内容会落成一条 tool=lan_message 的消息，
 * 这里把它渲染成卡片而不是默认的 JSON 详情：卡片里最多 8 行，点开看全文。
 * 手机端有一份同样的实现（ChatMessageLanMessage.kt）。
 */
export function LanMessageCard({ tool }: { tool: ToolPart }) {
  const meta = React.useMemo(() => parseMeta(tool.input), [tool.input]);
  const text = React.useMemo(
    () =>
      (tool.output ?? [])
        .filter((part) => part.type === "text")
        .map((part) => (part as { text: string }).text)
        .join("\n"),
    [tool.output],
  );
  // 详情走居中浮窗：窗口内直接展开会把整段消息撑长、把后续内容顶走
  const [detailOpen, setDetailOpen] = React.useState(false);

  return (
    <div className="bg-muted/40 w-full max-w-[85%] rounded-xl border p-3">
      <div className="text-primary text-[11px] leading-none">局域网消息·{meta.from}</div>
      {meta.title ? <div className="mt-1 text-sm font-medium">{meta.title}</div> : null}
      {meta.summary ? (
        <div className="text-muted-foreground mt-0.5 text-xs">{meta.summary}</div>
      ) : null}
      {text ? (
        <>
          <div className={cn("mt-1.5 text-xs leading-relaxed whitespace-pre-wrap line-clamp-6")}>
            {text}
          </div>
          <button
            className="text-primary mt-1 text-[11px]"
            onClick={() => setDetailOpen(true)}
            type="button"
          >
            查看全文
          </button>
        </>
      ) : null}
      {meta.note ? (
        <div className="text-muted-foreground mt-1.5 text-[11px]">{meta.note}</div>
      ) : null}
      {meta.address ? (
        <div className="text-muted-foreground/70 mt-1 text-[11px]">回连：{meta.address}</div>
      ) : null}

      {/* 全文浮窗：点外部关闭 */}
      {detailOpen ? (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          onClick={() => setDetailOpen(false)}
        >
          <div
            className="bg-background flex max-h-[85vh] w-full max-w-2xl flex-col overflow-hidden rounded-xl border shadow-lg"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="border-b px-4 py-3">
              <div className="text-sm font-medium">{meta.title || "局域网消息"}</div>
              <div className="text-muted-foreground text-xs">
                来自 {meta.from}
                {meta.summary ? " · " + meta.summary : ""}
              </div>
            </div>
            <div className="min-h-0 flex-1 overflow-y-auto px-4 py-3 text-sm leading-relaxed whitespace-pre-wrap">
              {text}
            </div>
            <div className="border-t px-4 py-2 text-right">
              <button
                className="text-muted-foreground hover:text-foreground text-sm"
                onClick={() => setDetailOpen(false)}
                type="button"
              >
                关闭
              </button>
            </div>
          </div>
        </div>
      ) : null}
    </div>
  );
}
