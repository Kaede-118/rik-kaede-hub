import * as React from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import {
  ArrowDown,
  ArrowUp,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  Clock3,
  Copy,
  Database,
  Ellipsis,
  Layers,
  FileDown,
  GitFork,
  Package,
  Pencil,
  Coins,
  RefreshCw,
  Repeat,
  Timer,
  Trash2,
  Zap,
} from "lucide-react";

import { estimatedCost, formatCost, isCostConfigured } from "~/lib/cost";
import { useSettingsStore } from "~/stores";
import type {
  AssistantProfile,
  MessageDto,
  MessageNodeDto,
  ProviderModel,
  TokenUsage,
  UIMessagePart,
} from "~/types";

import { copyTextToClipboard } from "~/lib/clipboard";
import { convertMessageToMarkdown, downloadMarkdown } from "~/lib/export-markdown";
import { cn } from "~/lib/utils";
import { Button } from "~/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "~/components/ui/dropdown-menu";
import { Popover, PopoverContent, PopoverTrigger } from "~/components/ui/popover";
import { ChatMessageAnnotationsRow } from "./chat-message-annotations";
import { ChatMessageAvatarRow } from "./chat-message-avatar-row";
import { ChatMessageEditedFiles, extractEditedFiles } from "./chat-message-edited-files";
import { WorkspaceFileProvider } from "./workspace-file-preview";
import { MessageParts } from "./message-part";

interface ChatMessageProps {
  node: MessageNodeDto;
  message: MessageDto;
  loading?: boolean;
  isLastMessage?: boolean;
  assistant?: AssistantProfile | null;
  model?: ProviderModel | null;
  onEdit?: (message: MessageDto) => void | Promise<void>;
  onRegenerate?: (messageId: string) => void | Promise<void>;
  onSelectBranch?: (nodeId: string, selectIndex: number) => void | Promise<void>;
  onDelete?: (messageId: string) => void | Promise<void>;
  onFork?: (messageId: string) => void | Promise<void>;
  onToolApproval?: (toolCallId: string, approved: boolean, reason: string, answer?: string) => void | Promise<void>;
  /** 会话累计到本条消息为止的总成本（元） */
  conversationCost?: number | null;
  /** 该消息所属助手绑定的工作区；为空时不显示本轮改过的文件 */
  workspaceId?: string | null;
}

function hasRenderablePart(part: UIMessagePart): boolean {
  switch (part.type) {
    case "text":
      return part.text.trim().length > 0;
    case "image":
    case "video":
    case "audio":
      return part.url.trim().length > 0;
    case "document":
      return part.url.trim().length > 0 || part.fileName.trim().length > 0;
    case "reasoning":
      return part.reasoning.trim().length > 0;
    case "tool":
      return true;
  }
}

function formatPartForCopy(part: UIMessagePart, t: TFunction): string | null {
  switch (part.type) {
    case "text":
      return part.text;
    case "image":
      return `[${t("chat_message.copy_image")}] ${part.url}`;
    case "video":
      return `[${t("chat_message.copy_video")}] ${part.url}`;
    case "audio":
      return `[${t("chat_message.copy_audio")}] ${part.url}`;
    case "document":
      return `[${t("chat_message.copy_document")}] ${part.fileName}`;
    case "reasoning":
      return part.reasoning;
    case "tool":
      return `[${t("chat_message.copy_tool")}] ${part.toolName}`;
  }
}

function buildCopyText(parts: UIMessagePart[], t: TFunction): string {
  return parts
    // 复制按钮只复制用户可见的正文/附件，不把思维链一起带走
    .filter((part) => part.type !== "reasoning")
    .map((part) => formatPartForCopy(part, t))
    .filter((value): value is string => Boolean(value && value.trim().length > 0))
    .join("\n\n")
    .trim();
}

function hasEditableContent(parts: UIMessagePart[]): boolean {
  return parts.some(
    (part) =>
      part.type === "text" ||
      part.type === "image" ||
      part.type === "video" ||
      part.type === "audio" ||
      part.type === "document",
  );
}

function formatNumber(value: number): string {
  return new Intl.NumberFormat().format(value);
}

function getDurationMs(createdAt: string, finishedAt?: string | null): number | null {
  const start = Date.parse(createdAt);
  if (Number.isNaN(start)) return null;

  const end = finishedAt ? Date.parse(finishedAt) : Date.now();
  if (Number.isNaN(end) || end <= start) return null;

  return end - start;
}

interface NerdStats {
  steps: number;
  totalUsage: TokenUsage;
  lastUsage: TokenUsage;
  contextTokens: number;
  contextPercent: number | null;
  cacheHitRate: number | null;
  ttftMs: number | null;
  durationMs: number | null;
  tps: number | null;
}

// 多轮工具调用时 usage 是各步累计值：行内展示累计输入/输出与总命中率，
// 上下文占用按最后一次请求的 prompt + completion 计算
function getNerdStats(
  message: MessageDto,
  usage: TokenUsage,
  contextLength?: number | null,
): NerdStats {
  const { createdAt, finishedAt, generationTimeMs } = message;
  // 没有 lastUsage 的旧消息退回用累计值
  const lastUsage = message.lastUsage ?? usage;
  const steps = message.stepCount ?? 1;
  const contextTokens = lastUsage.promptTokens + lastUsage.completionTokens;
  const contextPercent =
    contextLength && contextLength > 0
      ? Math.round((contextTokens / contextLength) * 100)
      : null;
  const cacheHitRate =
    usage.cachedTokens > 0 && usage.promptTokens > 0
      ? Math.round((usage.cachedTokens / usage.promptTokens) * 100)
      : null;
  // 旧消息没有记录生成耗时，退回用创建到完成的总时长估算
  const durationMs = generationTimeMs ?? getDurationMs(createdAt, finishedAt);
  const tps =
    durationMs && durationMs > 0 && usage.completionTokens > 0
      ? usage.completionTokens / (durationMs / 1000)
      : null;

  return {
    steps,
    totalUsage: usage,
    lastUsage,
    contextTokens,
    contextPercent,
    cacheHitRate,
    ttftMs: message.ttftMs ?? null,
    durationMs: durationMs && durationMs > 0 ? durationMs : null,
    tps,
  };
}

/** 上下文占用条：缓存 / 未命中输入 / 输出，剩余是窗口空余 */
function UsageContextBar({
  stats,
  contextLength,
}: {
  stats: NerdStats;
  contextLength?: number | null;
}) {
  const { t } = useTranslation("message");
  const total = stats.lastUsage.promptTokens;
  const cached = stats.lastUsage.cachedTokens;
  const input = Math.max(total - cached, 0);
  const output = stats.lastUsage.completionTokens;
  const capacity = Math.max(contextLength ?? 0, stats.contextTokens, 1);
  const free = Math.max(capacity - stats.contextTokens, 0);
  const segments = [
    { key: "cached", label: t("chat_message.cached"), tokens: cached, className: "bg-primary" },
    { key: "input", label: t("chat_message.input"), tokens: input, className: "bg-primary/45" },
    { key: "output", label: t("chat_message.output"), tokens: output, className: "bg-chart-3" },
    { key: "free", label: "", tokens: free, className: "bg-muted" },
  ].filter((segment) => segment.tokens > 0);

  return (
    <div className="space-y-1.5">
      <div className="flex h-2 w-full gap-[2px] overflow-hidden rounded-full">
        {segments.map((segment) => (
          <span
            className={cn("block h-full rounded-full", segment.className)}
            key={segment.key}
            style={{ width: `${Math.max((segment.tokens / capacity) * 100, 0.5)}%` }}
          />
        ))}
      </div>
      <div className="flex flex-wrap gap-x-3 gap-y-1 text-[11px] text-muted-foreground">
        {segments
          .filter((segment) => segment.label)
          .map((segment) => (
            <span className="inline-flex items-center gap-1" key={segment.key}>
              <span className={cn("size-1.5 rounded-full", segment.className)} />
              {segment.label} {formatNumber(segment.tokens)}
            </span>
          ))}
      </div>
    </div>
  );
}

function UsageDetailRow({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex items-center justify-between gap-6">
      <span className="text-muted-foreground">{label}</span>
      <span className="tabular-nums">{value}</span>
    </div>
  );
}

function parseToolOutputJson(text: string): unknown {
  const trimmed = text.trim();
  if (!trimmed) return null;

  try {
    return JSON.parse(trimmed);
  } catch {
    // Some models wrap JSON in fenced blocks.
    const fenced = trimmed.match(/^```(?:json)?\s*([\s\S]*?)\s*```$/i);
    if (!fenced) return null;
    try {
      return JSON.parse(fenced[1]);
    } catch {
      return null;
    }
  }
}

function buildCitationUrlMap(parts: UIMessagePart[]): Map<string, string> {
  const map = new Map<string, string>();

  parts.forEach((part) => {
    if (part.type !== "tool" || part.toolName !== "search_web") return;
    const outputText = part.output
      .filter((outputPart): outputPart is { type: "text"; text: string } => outputPart.type === "text")
      .map((outputPart) => outputPart.text)
      .join("\n");
    const parsed = parseToolOutputJson(outputText);
    if (!parsed || typeof parsed !== "object") return;
    const items = (parsed as { items?: unknown }).items;
    if (!Array.isArray(items)) return;

    items.forEach((item) => {
      if (!item || typeof item !== "object") return;
      const id = String((item as { id?: unknown }).id ?? "").trim();
      const url = String((item as { url?: unknown }).url ?? "").trim();
      if (!id || !url) return;
      if (!map.has(id)) {
        map.set(id, url);
      }
    });
  });

  return map;
}

const ChatMessageActionsRow = React.memo(({
  node,
  message,
  loading,
  alignRight,
  onEdit,
  onRegenerate,
  onSelectBranch,
  onDelete,
  onFork,
}: {
  node: MessageNodeDto;
  message: MessageDto;
  loading: boolean;
  alignRight: boolean;
  onEdit?: (message: MessageDto) => void | Promise<void>;
  onRegenerate?: (messageId: string) => void | Promise<void>;
  onSelectBranch?: (nodeId: string, selectIndex: number) => void | Promise<void>;
  onDelete?: (messageId: string) => void | Promise<void>;
  onFork?: (messageId: string) => void | Promise<void>;
}) => {
  const { t } = useTranslation("message");
  const [regenerating, setRegenerating] = React.useState(false);
  const [switchingBranch, setSwitchingBranch] = React.useState(false);
  const [deleting, setDeleting] = React.useState(false);
  const [forking, setForking] = React.useState(false);

  const handleCopy = React.useCallback(async () => {
    const text = buildCopyText(message.parts, t);
    if (!text) return;

    try {
      await copyTextToClipboard(text);
    } catch {
      // Ignore copy failures to keep action row interaction uninterrupted.
    }
  }, [message.parts, t]);

  const handleRegenerate = React.useCallback(async () => {
    if (!onRegenerate) return;

    if (message.role === "USER") {
      const confirmed = window.confirm(t("chat_message.regenerate_from_user_confirm"));
      if (!confirmed) return;
    }

    setRegenerating(true);
    try {
      await onRegenerate(message.id);
    } finally {
      setRegenerating(false);
    }
  }, [message.id, message.role, onRegenerate, t]);

  const handleSwitchBranch = React.useCallback(
    async (selectIndex: number) => {
      if (!onSelectBranch) return;
      if (selectIndex < 0 || selectIndex > node.messages.length - 1) return;
      if (selectIndex === node.selectIndex) return;

      setSwitchingBranch(true);
      try {
        await onSelectBranch(node.id, selectIndex);
      } finally {
        setSwitchingBranch(false);
      }
    },
    [node.id, node.messages.length, node.selectIndex, onSelectBranch],
  );

  const handleDelete = React.useCallback(async () => {
    if (!onDelete) return;

    const confirmed = window.confirm(t("chat_message.delete_confirm"));
    if (!confirmed) return;

    setDeleting(true);
    try {
      await onDelete(message.id);
    } finally {
      setDeleting(false);
    }
  }, [message.id, onDelete, t]);

  const handleFork = React.useCallback(async () => {
    if (!onFork) return;

    setForking(true);
    try {
      await onFork(message.id);
    } finally {
      setForking(false);
    }
  }, [message.id, onFork]);

  const canSwitchBranch = Boolean(onSelectBranch) && node.messages.length > 1;
  const canEdit =
    Boolean(onEdit) &&
    (message.role === "USER" || message.role === "ASSISTANT") &&
    hasEditableContent(message.parts);
  const actionDisabled = loading || switchingBranch || regenerating || deleting || forking;

  return (
    <div
      className={cn(
        "flex w-full items-center gap-1",
        alignRight ? "justify-end" : "justify-start",
      )}
    >
      <Button
        aria-label={t("chat_message.copy_message")}
        disabled={actionDisabled}
        onClick={() => {
          void handleCopy();
        }}
        size="icon-xs"
        title={t("chat_message.copy")}
        type="button"
        variant="ghost"
      >
        <Copy className="size-3.5" />
      </Button>

      {canEdit && (
        <Button
          aria-label={t("chat_message.edit_message")}
          disabled={actionDisabled}
          onClick={() => {
            void onEdit?.(message);
          }}
          size="icon-xs"
          title={t("chat_message.edit")}
          type="button"
          variant="ghost"
        >
          <Pencil className="size-3.5" />
        </Button>
      )}

      {onRegenerate && (
        <Button
          aria-label={t("chat_message.regenerate")}
          disabled={actionDisabled}
          onClick={() => {
            void handleRegenerate();
          }}
          size="icon-xs"
          title={t("chat_message.regenerate")}
          type="button"
          variant="ghost"
        >
          <RefreshCw className={cn("size-3.5", regenerating && "animate-spin")} />
        </Button>
      )}

      {canSwitchBranch && (
        <>
          <Button
            aria-label={t("chat_message.previous_branch")}
            disabled={actionDisabled || node.selectIndex <= 0}
            onClick={() => {
              void handleSwitchBranch(node.selectIndex - 1);
            }}
            size="icon-xs"
            title={t("chat_message.previous_branch")}
            type="button"
            variant="ghost"
          >
            <ChevronLeft className="size-3.5" />
          </Button>
          <span className="text-[11px] text-muted-foreground">
            {node.selectIndex + 1}/{node.messages.length}
          </span>
          <Button
            aria-label={t("chat_message.next_branch")}
            disabled={actionDisabled || node.selectIndex >= node.messages.length - 1}
            onClick={() => {
              void handleSwitchBranch(node.selectIndex + 1);
            }}
            size="icon-xs"
            title={t("chat_message.next_branch")}
            type="button"
            variant="ghost"
          >
            <ChevronRight className="size-3.5" />
          </Button>
        </>
      )}

      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button
            aria-label={t("chat_message.more_actions")}
            disabled={actionDisabled}
            size="icon-xs"
            title={t("chat_message.more_actions")}
            type="button"
            variant="ghost"
          >
            <Ellipsis className="size-3.5" />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align={alignRight ? "end" : "start"}>
          <DropdownMenuItem
            onSelect={() => {
              const content = convertMessageToMarkdown(message, false);
              downloadMarkdown(content, `message-${message.id}.md`);
            }}
          >
            <FileDown className="size-3.5" />
            {t("chat_message.export_markdown")}
          </DropdownMenuItem>
          <DropdownMenuItem
            onSelect={() => {
              const content = convertMessageToMarkdown(message, true);
              downloadMarkdown(content, `message-${message.id}.md`);
            }}
          >
            <FileDown className="size-3.5" />
            {t("chat_message.export_markdown_with_reasoning")}
          </DropdownMenuItem>
          {onFork && (
            <DropdownMenuItem
              disabled={actionDisabled}
              onSelect={() => {
                void handleFork();
              }}
            >
              <GitFork className="size-3.5" />
              {t("chat_message.create_fork")}
            </DropdownMenuItem>
          )}
          {onDelete && (
            <DropdownMenuItem
              variant="destructive"
              disabled={actionDisabled}
              onSelect={() => {
                void handleDelete();
              }}
            >
              <Trash2 className="size-3.5" />
              {t("chat_message.delete")}
            </DropdownMenuItem>
          )}
        </DropdownMenuContent>
      </DropdownMenu>
    </div>
  );
});

const ChatMessageNerdLineRow = React.memo(({
  message,
  alignRight,
  contextLength,
  conversationCost,
}: {
  message: MessageDto;
  alignRight: boolean;
  contextLength?: number | null;
  /** 会话累计到本条消息为止的总成本（元） */
  conversationCost?: number | null;
}) => {
  const { t } = useTranslation("message");
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const costSetting = useSettingsStore((state) => state.settings?.costSetting);

  if (!displaySetting?.showTokenUsage || !message.usage) {
    return null;
  }

  const stats = getNerdStats(message, message.usage, contextLength);
  // 单轮成本：按当前单价估算；未配置单价时不显示
  const messageCost = isCostConfigured(costSetting)
    ? estimatedCost(stats.totalUsage, costSetting)
    : null;
  const chips: Array<{ key: string; icon: React.ReactNode; label: string }> = [];

  if (stats.steps > 1) {
    chips.push({
      key: "steps",
      icon: <Repeat className="size-3" />,
      label: t("chat_message.step_count", { count: stats.steps }),
    });
  }

  // 输入/输出都用累计值，与手机端一致
  chips.push({
    key: "prompt",
    icon: <ArrowUp className="size-3" />,
    label: t("chat_message.prompt_tokens", {
      promptTokens: formatNumber(stats.totalUsage.promptTokens),
    }),
  });
  chips.push({
    key: "completion",
    icon: <ArrowDown className="size-3" />,
    label: t("chat_message.completion_tokens", {
      completionTokens: formatNumber(stats.totalUsage.completionTokens),
    }),
  });

  if (stats.cacheHitRate !== null) {
    chips.push({
      key: "cache",
      icon: <Database className="size-3" />,
      label: t("chat_message.cache_with_rate", {
        cached: formatNumber(stats.totalUsage.cachedTokens),
        rate: stats.cacheHitRate,
      }),
    });
  }

  // 成本放在命中率之后：读起来是「输入 → 输出 → 缓存命中 → 因此省下多少钱」
  if (messageCost !== null) {
    chips.push({
      key: "cost",
      icon: <Coins className="size-3" />,
      label: t("chat_message.cost_with_value", { value: formatCost(messageCost) }),
    });
  }

  chips.push({
    key: "context",
    icon: <Layers className="size-3" />,
    label:
      stats.contextPercent !== null
        ? t("chat_message.context_with_percent", {
            tokens: formatNumber(stats.contextTokens),
            percent: stats.contextPercent,
          })
        : t("chat_message.context_with_tokens", {
            tokens: formatNumber(stats.contextTokens),
          }),
  });

  if (stats.ttftMs !== null) {
    chips.push({
      key: "ttft",
      icon: <Timer className="size-3" />,
      label: t("chat_message.ttft_seconds", { value: (stats.ttftMs / 1000).toFixed(1) }),
    });
  }

  if (stats.tps !== null) {
    chips.push({
      key: "speed",
      icon: <Zap className="size-3" />,
      label: t("chat_message.tokens_per_second", { value: stats.tps.toFixed(1) }),
    });
  }

  if (stats.durationMs !== null) {
    chips.push({
      key: "duration",
      icon: <Clock3 className="size-3" />,
      label: t("chat_message.duration_seconds", {
        value: (stats.durationMs / 1000).toFixed(1),
      }),
    });
  }

  const contextWindow =
    contextLength && contextLength > 0
      ? t("chat_message.context_window", {
          used: formatNumber(stats.contextTokens),
          total: formatNumber(contextLength),
          percent: stats.contextPercent ?? 0,
        })
      : formatNumber(stats.contextTokens);

  // 与手机端一致：上下文及其后的指标固定从第二行开始
  const secondLineKeys = new Set(["context", "ttft", "speed", "duration"]);
  const firstLine = chips.filter((item) => !secondLineKeys.has(item.key));
  const secondLine = chips.filter((item) => secondLineKeys.has(item.key));

  const renderChips = (items: typeof chips) =>
    items.map((item) => (
      <span className="inline-flex items-center gap-1" key={item.key}>
        {item.icon}
        <span>{item.label}</span>
      </span>
    ));

  return (
    <Popover>
      <PopoverTrigger asChild>
        <button
          className="flex w-full flex-col gap-1 rounded-md text-left text-[11px] text-muted-foreground/50 transition-colors hover:text-muted-foreground"
          type="button"
        >
          <span
            className={cn(
              "flex w-full flex-wrap items-center gap-x-3 gap-y-1",
              alignRight ? "justify-end" : "justify-start",
            )}
          >
            {renderChips(firstLine)}
          </span>
          {secondLine.length > 0 ? (
            <span
              className={cn(
                "flex w-full flex-wrap items-center gap-x-3 gap-y-1",
                alignRight ? "justify-end" : "justify-start",
              )}
            >
              {renderChips(secondLine)}
            </span>
          ) : null}
        </button>
      </PopoverTrigger>
      <PopoverContent align={alignRight ? "end" : "start"} className="w-72 p-3 text-xs" side="top">
        <div className="space-y-2">
          <div className="text-sm font-medium">{t("chat_message.usage_title")}</div>
          <div className="flex items-center justify-between text-[11px]">
            <span className="text-muted-foreground">{t("chat_message.context")}</span>
            <span className="tabular-nums">{contextWindow}</span>
          </div>
          <UsageContextBar contextLength={contextLength} stats={stats} />
          <div className="space-y-1.5 pt-1">
            <UsageDetailRow
              label={t("chat_message.step_count_label")}
              value={String(stats.steps)}
            />
            <UsageDetailRow
              label={t("chat_message.total_input")}
              value={formatNumber(stats.totalUsage.promptTokens)}
            />
            {stats.totalUsage.cachedTokens > 0 ? (
              <UsageDetailRow
                label={t("chat_message.total_cached")}
                value={formatNumber(stats.totalUsage.cachedTokens)}
              />
            ) : null}
            {stats.cacheHitRate !== null ? (
              <UsageDetailRow
                label={t("chat_message.cache_hit_rate")}
                value={String(stats.cacheHitRate) + "%"}
              />
            ) : null}
            <UsageDetailRow
              label={t("chat_message.total_output")}
              value={formatNumber(stats.totalUsage.completionTokens)}
            />
            {messageCost !== null ? (
              <UsageDetailRow
                label={t("chat_message.cost_label")}
                value={formatCost(messageCost)}
              />
            ) : null}
            {conversationCost != null ? (
              <UsageDetailRow
                label={t("chat_message.total_cost_label")}
                value={formatCost(conversationCost)}
              />
            ) : null}
            {stats.ttftMs !== null ? (
              <UsageDetailRow
                label={t("chat_message.ttft")}
                value={t("chat_message.duration_seconds", {
                  value: (stats.ttftMs / 1000).toFixed(1),
                })}
              />
            ) : null}
            {stats.tps !== null ? (
              <UsageDetailRow
                label={t("chat_message.speed_label")}
                value={t("chat_message.tokens_per_second", { value: stats.tps.toFixed(1) })}
              />
            ) : null}
            {stats.durationMs !== null ? (
              <UsageDetailRow
                label={t("chat_message.duration_label")}
                value={t("chat_message.duration_seconds", {
                  value: (stats.durationMs / 1000).toFixed(1),
                })}
              />
            ) : null}
          </div>
        </div>
      </PopoverContent>
    </Popover>
  );
});

// Messages above the divider stay readable but are no longer sent to the model;
// this summary replaces them. Collapsed by default so it does not interrupt the history.
const ChatMessageContextCheckpoint = React.memo(({
  message,
  onEdit,
  onDelete,
}: {
  message: MessageDto;
  onEdit?: (message: MessageDto) => void | Promise<void>;
  onDelete?: (messageId: string) => void | Promise<void>;
}) => {
  const { t } = useTranslation("message");
  const [expanded, setExpanded] = React.useState(false);
  const [deleting, setDeleting] = React.useState(false);

  const handleDelete = React.useCallback(async () => {
    if (!onDelete) return;

    const confirmed = window.confirm(t("chat_message.context_checkpoint_delete_confirm"));
    if (!confirmed) return;

    setDeleting(true);
    try {
      await onDelete(message.id);
    } finally {
      setDeleting(false);
    }
  }, [message.id, onDelete, t]);

  return (
    <div className="flex w-full flex-col gap-2" data-message-role="context-checkpoint">
      <button
        aria-expanded={expanded}
        className="flex w-full items-center gap-2 py-2 text-xs text-muted-foreground hover:text-foreground"
        onClick={() => setExpanded((value) => !value)}
        type="button"
      >
        <span className="h-px flex-1 bg-border" />
        <Package className="size-3.5" />
        <span>{t("chat_message.context_checkpoint")}</span>
        {expanded ? <ChevronUp className="size-3.5" /> : <ChevronDown className="size-3.5" />}
        <span className="h-px flex-1 bg-border" />
      </button>

      {expanded && (
        <div className="flex flex-col gap-2 rounded-lg bg-muted px-4 py-3 text-sm">
          <p className="text-xs text-muted-foreground">{t("chat_message.context_checkpoint_hint")}</p>
          <MessageParts parts={message.parts} />
          {(onEdit || onDelete) && (
            <div className="flex justify-end gap-1">
              {onEdit && (
                <Button
                  disabled={deleting}
                  onClick={() => {
                    void onEdit(message);
                  }}
                  size="xs"
                  type="button"
                  variant="ghost"
                >
                  <Pencil className="size-3.5" />
                  {t("chat_message.edit")}
                </Button>
              )}
              {onDelete && (
                <Button
                  className="text-destructive hover:text-destructive"
                  disabled={deleting}
                  onClick={() => {
                    void handleDelete();
                  }}
                  size="xs"
                  type="button"
                  variant="ghost"
                >
                  <Trash2 className="size-3.5" />
                  {t("chat_message.delete")}
                </Button>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
});

export const ChatMessage = React.memo(({
  node,
  message,
  loading = false,
  isLastMessage = false,
  assistant,
  model,
  onEdit,
  onRegenerate,
  onSelectBranch,
  onDelete,
  onFork,
  onToolApproval,
  conversationCost,
  workspaceId,
}: ChatMessageProps) => {
  const isUser = message.role === "USER";
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const editedFiles = React.useMemo(() => extractEditedFiles(message), [message.parts]);
  // 思考块与正文分开渲染：思考和工具调用同属 thinking 区，一起放气泡外；
  // 只有正文进气泡。r 和 tool 分开拆会让「思考步骤」和「工具调用」断成两块。
  const reasoningParts = React.useMemo(
    () => message.parts.filter((part) => part.type === "reasoning" || part.type === "tool"),
    [message.parts],
  );
  const contentParts = React.useMemo(
    () => message.parts.filter((part) => part.type !== "reasoning" && part.type !== "tool"),
    [message.parts],
  );
  // 助手消息是否套气泡：跟手机端同一个开关，未配置时默认开启
  const showAssistantBubble = !isUser && displaySetting?.showAssistantBubble !== false;
  const hasMessageContent = message.parts.some(hasRenderablePart);
  const showActions = isLastMessage ? !loading : hasMessageContent;
  const citationUrlMap = React.useMemo(() => buildCitationUrlMap(message.parts), [message.parts]);
  const handleClickCitation = React.useCallback(
    (citationId: string) => {
      const url = citationUrlMap.get(citationId.trim());
      if (!url || typeof window === "undefined") return;
      window.open(url, "_blank", "noopener,noreferrer");
    },
    [citationUrlMap],
  );

  if (message.isContextCheckpoint) {
    return <ChatMessageContextCheckpoint message={message} onEdit={onEdit} onDelete={onDelete} />;
  }

  return (
    <div
      className={cn("flex flex-col gap-2", isUser ? "items-end" : "items-start")}
      data-message-role={message.role.toLowerCase()}
      data-message-loading={loading || undefined}
    >
      <div className="flex w-full flex-col gap-1.5">
        <ChatMessageAvatarRow
          message={message}
          hasMessageContent={hasMessageContent}
          loading={loading}
          assistant={assistant}
          model={model}
        />

        <WorkspaceFileProvider workspaceId={workspaceId ?? null} files={editedFiles}>
          {reasoningParts.length > 0 ? (
            <div className={cn("flex w-full", isUser ? "justify-end" : "justify-start")}>
              <div className={cn(isUser || showAssistantBubble ? "max-w-[85%]" : "w-full")}>
                <MessageParts
                  parts={reasoningParts}
                  loading={loading}
                  onToolApproval={onToolApproval}
                  onClickCitation={handleClickCitation}
                />
              </div>
            </div>
          ) : null}

          {contentParts.length > 0 ? (
            <div className={cn("flex w-full", isUser ? "justify-end" : "justify-start")}>
              <div
                data-message-bubble
                className={cn(
                  "flex flex-col gap-2 text-sm",
                  isUser
                    ? "max-w-[85%] rounded-lg bg-muted px-3 py-2"
                    : showAssistantBubble
                      ? "max-w-[85%] rounded-lg bg-muted/60 px-3 py-2"
                      : "w-full",
                )}
              >
                <MessageParts
                  parts={contentParts}
                  loading={loading}
                  onToolApproval={onToolApproval}
                  onClickCitation={handleClickCitation}
                />
              </div>
            </div>
          ) : null}
        </WorkspaceFileProvider>
      </div>

      {showActions && (
        // Offset half the difference between the 24px button and its 14px icon.
        <div data-message-actions className={isUser ? "-mr-1.25" : "-ml-1.25"}>
          <ChatMessageActionsRow
            node={node}
            message={message}
            loading={loading}
            alignRight={isUser}
            onEdit={onEdit}
            onRegenerate={onRegenerate}
            onSelectBranch={onSelectBranch}
            onDelete={onDelete}
            onFork={onFork}
          />
        </div>
      )}

      {!isUser ? <ChatMessageEditedFiles message={message} workspaceId={workspaceId} /> : null}

      <ChatMessageAnnotationsRow annotations={message.annotations} alignRight={isUser} />

      <ChatMessageNerdLineRow
        alignRight={isUser}
        contextLength={model?.contextLength}
        message={message}
        conversationCost={conversationCost}
      />
    </div>
  );
});
