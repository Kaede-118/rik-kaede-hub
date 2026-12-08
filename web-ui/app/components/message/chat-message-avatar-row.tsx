import { useTranslation } from "react-i18next";

import { AIIcon } from "~/components/ui/ai-icon";
import { UIAvatar } from "~/components/ui/ui-avatar";
import { useSettingsStore } from "~/stores";
import type { AssistantProfile, MessageDto, ProviderModel } from "~/types";

export interface ChatMessageAuthorProps {
  message: MessageDto;
  hasMessageContent: boolean;
  loading: boolean;
  assistant?: AssistantProfile | null;
  model?: ProviderModel | null;
}

function formatTimestampValue(timestamp: number, locale?: string): string | null {
  if (Number.isNaN(timestamp)) return null;
  // 对齐 QQ 的紧凑排版：只显示时:分，不是今天的消息才带上月/日
  const date = new Date(timestamp);
  const today = new Date();
  const sameDay =
    date.getFullYear() === today.getFullYear() &&
    date.getMonth() === today.getMonth() &&
    date.getDate() === today.getDate();
  return new Intl.DateTimeFormat(
    locale || undefined,
    sameDay
      ? { hour: "2-digit", minute: "2-digit" }
      : { month: "numeric", day: "numeric", hour: "2-digit", minute: "2-digit" },
  ).format(date);
}

function formatMessageTimestamp(
  createdAt: string,
  ttftMs?: number | null,
  locale?: string,
): string | null {
  // 助手消息显示首 token 到达时间：开始请求 + TTFT，与首字延迟同一口径
  return formatTimestampValue(Date.parse(createdAt) + (ttftMs ?? 0), locale);
}

/** 用户消息的昵称（设置里的昵称，缺省用默认名） */
function useUserName(): string {
  const { t } = useTranslation(["page"]);
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  return (
    displaySetting?.userNickname.trim() ||
    t("page:conversations.user.default_name", { defaultValue: "User" })
  );
}

/**
 * 消息头像：QQ 式排版里固定贴在内容区左侧（自己消息由父容器翻转，落到右侧）。
 * 与名字行分开导出，方便调用方把「头像列 / 内容列」排成左右两栏。
 */
export function ChatMessageAvatar({ message, hasMessageContent, loading, assistant, model }: ChatMessageAuthorProps) {
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const userName = useUserName();

  if (!hasMessageContent) return null;

  if (message.role === "USER") {
    if (!displaySetting?.showUserAvatar) return null;
    return <UIAvatar name={userName} avatar={displaySetting.userAvatar} className="size-12" />;
  }

  if (message.role !== "ASSISTANT") return null;

  const showModelIcon = displaySetting?.showModelIcon !== false;
  if (!showModelIcon) return null;

  const modelInfo = model ?? message.modelSnapshot ?? null;
  const useAssistantAvatar = assistant?.useAssistantAvatar === true;
  const defaultAssistantName = "Assistant";
  const assistantName = assistant?.name?.trim() || defaultAssistantName;

  if (useAssistantAvatar) {
    return <UIAvatar name={assistantName} avatar={assistant?.avatar} className="size-12" />;
  }
  if (!modelInfo) return null;
  return (
    <AIIcon
      name={modelInfo.modelId}
      size={48}
      loading={loading}
      className="bg-secondary"
      imageClassName="h-[72%] w-[72%]"
    />
  );
}

/**
 * 名字 + 时间：QQ 里显示在气泡上方第一行。
 * 助手消息沿用 showModelName 开关（默认关闭时返回 null，只留时间在别处）。
 */
export function ChatMessageName({
  message,
  assistant,
  model,
  timestampMs,
}: Omit<ChatMessageAuthorProps, "loading" | "hasMessageContent"> & {
  /** 这一段的独立时间（SNS 式分段渲染用）；不传则退回消息级时间 */
  timestampMs?: number;
}) {
  const { i18n } = useTranslation(["common", "page"]);
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const userName = useUserName();
  const createdAtLabel = timestampMs
    ? formatTimestampValue(timestampMs, i18n.language)
    : formatMessageTimestamp(
        message.createdAt,
        message.role === "ASSISTANT" ? message.ttftMs : null,
        i18n.language,
      );

  if (message.role === "USER") {
    return (
      <div className="flex min-w-0 items-baseline gap-1.5">
        <span className="truncate text-xs font-medium text-foreground/90">{userName}</span>
        {createdAtLabel ? (
          <span className="shrink-0 text-[11px] tabular-nums text-muted-foreground/70">{createdAtLabel}</span>
        ) : null}
      </div>
    );
  }

  if (message.role !== "ASSISTANT" || displaySetting?.showModelName !== true) {
    return null;
  }

  const modelInfo = model ?? message.modelSnapshot ?? null;
  const title =
    (assistant?.useAssistantAvatar ? assistant?.name?.trim() : modelInfo?.displayName?.trim() || modelInfo?.modelId?.trim()) ||
    (assistant?.name?.trim() || "Assistant");

  return (
    <div className="flex min-w-0 items-baseline gap-1.5">
      <span className="truncate text-xs font-medium text-foreground/90">{title}</span>
      {createdAtLabel ? (
        <span className="shrink-0 text-[11px] tabular-nums text-muted-foreground/70">{createdAtLabel}</span>
      ) : null}
    </div>
  );
}
