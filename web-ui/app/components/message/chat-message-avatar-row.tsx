import { useTranslation } from "react-i18next";

import { AIIcon } from "~/components/ui/ai-icon";
import { UIAvatar } from "~/components/ui/ui-avatar";
import { useSettingsStore } from "~/stores";
import type { AssistantProfile, MessageDto, ProviderModel } from "~/types";

export interface ChatMessageAvatarRowProps {
  message: MessageDto;
  hasMessageContent: boolean;
  loading: boolean;
  assistant?: AssistantProfile | null;
  model?: ProviderModel | null;
}

function formatMessageTimestamp(
  createdAt: string,
  ttftMs?: number | null,
  locale?: string,
): string | null {
  // 助手消息显示首 token 到达时间：开始请求 + TTFT，与首字延迟同一口径
  const timestamp = Date.parse(createdAt) + (ttftMs ?? 0);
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

export function ChatMessageAvatarRow({
  message,
  hasMessageContent,
  loading,
  assistant,
  model,
}: ChatMessageAvatarRowProps) {
  const { t, i18n } = useTranslation(["common", "page"]);
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);

  if (!hasMessageContent) {
    return null;
  }

  const createdAtLabel = formatMessageTimestamp(
    message.createdAt,
    message.role === "ASSISTANT" ? message.ttftMs : null,
    i18n.language,
  );

  if (message.role === "USER") {
    if (!displaySetting?.showUserAvatar) {
      return null;
    }

    const userName =
      displaySetting.userNickname.trim() ||
      t("page:conversations.user.default_name", { defaultValue: "User" });

    return (
      <div className="flex w-full justify-end">
        <div className="flex items-center gap-2">
          <div className="flex min-w-0 items-baseline gap-1.5">
            <span className="truncate text-xs font-medium text-foreground/90">{userName}</span>
            {createdAtLabel ? (
              <span className="shrink-0 text-[11px] tabular-nums text-muted-foreground/70">
                {createdAtLabel}
              </span>
            ) : null}
          </div>
          <UIAvatar name={userName} avatar={displaySetting.userAvatar} className="size-8" />
        </div>
      </div>
    );
  }

  if (message.role !== "ASSISTANT") {
    return null;
  }

  const showModelIcon = displaySetting?.showModelIcon !== false;
  const showModelName = displaySetting?.showModelName === true;

  // 模型被删除后用消息上的快照；两者都没有时退回助手名称，时间照常显示
  const modelInfo = model ?? message.modelSnapshot ?? null;
  const useAssistantAvatar = assistant?.useAssistantAvatar === true;
  const defaultAssistantName = t("common:quick_jump.role_assistant", { defaultValue: "Assistant" });
  const assistantName = assistant?.name?.trim() || defaultAssistantName;
  const modelName = modelInfo
    ? modelInfo.displayName.trim() || modelInfo.modelId.trim() || defaultAssistantName
    : assistantName;
  const title = useAssistantAvatar ? assistantName : modelName;

  const icon = !showModelIcon ? null : useAssistantAvatar ? (
    <UIAvatar name={assistantName} avatar={assistant?.avatar} className="size-8" />
  ) : modelInfo ? (
    <AIIcon
      name={modelInfo.modelId}
      size={32}
      loading={loading}
      className="bg-secondary"
      imageClassName="h-[72%] w-[72%]"
    />
  ) : null;
  if (!icon && !showModelName) {
    return null;
  }

  return (
    <div className="flex w-full justify-start">
      <div className="flex min-w-0 items-center gap-2">
        {icon}
        {showModelName ? (
          <div className="flex min-w-0 items-baseline gap-1.5">
            <span className="truncate text-xs font-medium text-foreground/90">{title}</span>
            {createdAtLabel ? (
              <span className="shrink-0 text-[11px] tabular-nums text-muted-foreground/70">
                {createdAtLabel}
              </span>
            ) : null}
          </div>
        ) : null}
      </div>
    </div>
  );
}
