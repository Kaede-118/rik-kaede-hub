import * as React from "react";
import { Zap } from "lucide-react";
import { useTranslation } from "react-i18next";

import type { QueuedMessageDto } from "~/types";
import api from "~/services/api";

interface QueuedMessagesBarProps {
  /** 生成中排队、等本轮结束后发送的消息 */
  queued?: QueuedMessageDto[];
  /** 已经插进当前生成回合的消息 */
  steering?: QueuedMessageDto[];
  /** 当前是否在生成：空闲时不显示排队提示，避免发送瞬间闪一下 */
  isGenerating?: boolean;
  /** 会话 id：点「立即插话」时把这条提前发出去 */
  conversationId?: string;
}

/**
 * 输入框上方的队列提示。
 *
 * 之前生成中发消息完全没有反馈，看起来像是「卡住了」；
 * 这里把「排队中」和「已插入本轮」分开显示，让用户知道消息去了哪里。
 * 每条排队消息还提供「立即插话」：打断当前生成，立刻发这一条。
 */
export function QueuedMessagesBar({
  queued,
  steering,
  isGenerating = true,
  conversationId,
}: QueuedMessagesBarProps) {
  const { t } = useTranslation("input");
  const queuedItems = queued ?? [];
  const steeringItems = steering ?? [];
  const hasItems = queuedItems.length > 0 || steeringItems.length > 0;

  // 发送后消息会先短暂入队再被消费，直接渲染会闪一下；延迟 400ms 再显示
  const [visible, setVisible] = React.useState(false);
  React.useEffect(() => {
    if (!hasItems || !isGenerating) {
      setVisible(false);
      return;
    }
    const timer = window.setTimeout(() => setVisible(true), 400);
    return () => window.clearTimeout(timer);
  }, [hasItems, isGenerating]);

  /** 立即插话：服务端会打断当前生成并把这条提到队首 */
  const handleInterrupt = React.useCallback(
    async (id: string) => {
      if (!conversationId) return;
      try {
        await api.post(`conversations/${conversationId}/queue/${id}/interrupt`, {});
      } catch {
        // 失败不弹错，队列状态会由 SSE 自行校正
      }
    },
    [conversationId],
  );

  if (!visible || !hasItems) return null;

  return (
    <div className="mx-auto mb-1.5 flex w-full max-w-3xl flex-col gap-1 rounded-lg border border-dashed px-3 py-2 text-xs">
      {steeringItems.length > 0 && (
        <div className="text-primary">
          {t("chat.queue_steering", { count: steeringItems.length })}
        </div>
      )}
      {queuedItems.length > 0 && (
        <div className="text-muted-foreground">
          <div>{t("chat.queue_pending", { count: queuedItems.length })}</div>
          <ul className="mt-1 space-y-0.5">
            {queuedItems.map((item) => (
              <li className="flex items-center gap-2" key={item.id}>
                <span className="min-w-0 flex-1 truncate">
                  {"· "}
                  {item.text}
                  {item.hasAttachments ? t("chat.queue_attachment") : ""}
                </span>
                <button
                  className="inline-flex shrink-0 items-center gap-0.5 rounded-md border border-primary/40 px-1.5 py-0.5 text-[11px] text-primary transition-colors hover:bg-primary/10 disabled:cursor-not-allowed disabled:opacity-50"
                  disabled={!conversationId}
                  onClick={() => {
                    void handleInterrupt(item.id);
                  }}
                  title={t("chat.queue_interrupt_hint")}
                  type="button"
                >
                  <Zap className="size-3" />
                  {t("chat.queue_interrupt")}
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
