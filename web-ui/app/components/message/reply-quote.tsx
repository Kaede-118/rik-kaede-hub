import * as React from "react";

import { cn } from "~/lib/utils";
import type { ReplyRef } from "~/types";

/**
 * 气泡上方的引用条：显示被引用消息的角色与摘要，点击跳转到那条消息。
 *
 * 只显示写入时留下的 40 字摘要，不回贴原文 —— 和请求里「不复制原文」保持一致。
 */
export function ReplyQuoteCard({
  reply,
  onJump,
  alignRight = false,
}: {
  reply: ReplyRef;
  onJump?: () => void;
  alignRight?: boolean;
}) {

  return (
    <button
      className={cn(
        "border-primary/60 bg-muted/50 hover:bg-muted flex max-w-full items-center gap-2 rounded-md border-l-2 px-2 py-1 text-left transition-colors",
        alignRight && "self-end",
        !onJump && "cursor-default",
      )}
      onClick={onJump}
      type="button"
    >
      <div className="min-w-0">
        <div className="text-primary text-[11px] leading-none">引用</div>
        {reply.preview ? (
          <div className="text-muted-foreground mt-0.5 truncate text-xs leading-tight">
            {reply.preview}
          </div>
        ) : null}
      </div>
    </button>
  );
}
