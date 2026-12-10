import * as React from "react";
import { createPortal } from "react-dom";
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
  LoaderCircle,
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
import { formatTokens } from "~/lib/format";
import { getConversationMessageAnchorId } from "~/components/conversation-quick-jump";
import { LanMessageCard } from "./lan-message-card";
import { ReplyQuoteCard } from "./reply-quote";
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
import { ChatMessageAvatar, ChatMessageName } from "./chat-message-avatar-row";
import { ChatMessageEditedFiles, extractEditedFiles } from "./chat-message-edited-files";
import { WorkspaceFileProvider } from "./workspace-file-preview";
import { MessageParts } from "./message-part";
import { MessageToolsRow } from "./message-tools-row";
import { buildMessageSegments } from "./message-segments";
import { EmojiImage } from "./emoji-image";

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
  /** 右键菜单里选了「引用」：把这条消息交给页面存进输入框的引用条 */
  onQuote?: (message: MessageDto) => void;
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



// 用量行里的 token 数一律走 formatTokens，口径与移动端一致（见 ~/lib/format.ts）
function formatNumber(value: number): string {
  return formatTokens(value);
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
  /** 整轮总耗时：从创建到最终完成（含多次工具调用），durationMs 只是最后一次请求 */
  totalDurationMs: number | null;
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
  // 整轮总耗时：多步工具调用时和单次请求耗时差别很大
  const totalDurationMs = getDurationMs(createdAt, finishedAt);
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
    totalDurationMs: totalDurationMs && totalDurationMs > 0 ? totalDurationMs : null,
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
  // 「选择并复制」：弹一个只读文本框让人自己挑一段，移动端长按菜单同款
  const [selectCopyOpen, setSelectCopyOpen] = React.useState(false);
  const selectCopyRef = React.useRef<HTMLTextAreaElement>(null);

  const handleCopy = React.useCallback(async () => {
    const text = buildCopyText(message.parts, t);
    if (!text) return;

    try {
      await copyTextToClipboard(text);
    } catch {
      // Ignore copy failures to keep action row interaction uninterrupted.
    }
  }, [message.parts, t]);

  // 选择并复制：打开后自动全选，方便整段复制或手动框选一部分
  const selectCopyText = React.useMemo(
    () => buildCopyText(message.parts, t),
    [message.parts, t],
  );

  React.useEffect(() => {
    if (!selectCopyOpen) return;
    const timer = window.setTimeout(() => {
      selectCopyRef.current?.focus();
      selectCopyRef.current?.select();
    }, 30);
    return () => window.clearTimeout(timer);
  }, [selectCopyOpen]);

  // 分享：能用系统分享面板就用，不支持的浏览器退回复制
  const handleShare = React.useCallback(async () => {
    const text = buildCopyText(message.parts, t);
    if (!text) return;
    if (typeof navigator !== "undefined" && typeof navigator.share === "function") {
      try {
        await navigator.share({ text });
        return;
      } catch {
        // 用户取消或浏览器拒绝，退回复制
      }
    }
    try {
      await copyTextToClipboard(text);
    } catch {
      // 复制失败就算了，不打断操作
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
  // 编辑不受 loading 限制：生成中点它就是要打断当前回复
  const editDisabled = switchingBranch || regenerating || deleting || forking;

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
          disabled={editDisabled}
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
          <DropdownMenuItem onSelect={() => setSelectCopyOpen(true)}>
            <Copy className="size-3.5" />
            {t("chat_message.select_and_copy")}
          </DropdownMenuItem>
          <DropdownMenuItem onSelect={() => void handleShare()}>
            <ArrowUp className="size-3.5" />
            {t("chat_message.share")}
          </DropdownMenuItem>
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

      {/* 选择并复制：只读文本框，自动全选，可手动框选一部分 */}
      {selectCopyOpen ? (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          onClick={() => setSelectCopyOpen(false)}
        >
          <div
            className="bg-background flex max-h-[80vh] w-full max-w-2xl flex-col overflow-hidden rounded-xl border shadow-lg"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="border-b px-4 py-3 text-sm font-medium">
              {t("chat_message.select_and_copy")}
            </div>
            <div className="min-h-0 flex-1 p-3">
              <textarea
                ref={selectCopyRef}
                className="h-full min-h-[40vh] w-full resize-none rounded-md border bg-muted/20 p-3 text-sm outline-none"
                readOnly
                value={selectCopyText}
              />
            </div>
            <div className="flex justify-end gap-2 border-t px-4 py-2">
              <Button
                size="sm"
                variant="ghost"
                type="button"
                onClick={() => setSelectCopyOpen(false)}
              >
                {t("common:close")}
              </Button>
              <Button
                size="sm"
                type="button"
                onClick={() => void handleCopy().then(() => setSelectCopyOpen(false))}
              >
                {t("chat_message.copy")}
              </Button>
            </div>
          </div>
        </div>
      ) : null}
    </div>
  );
});

/** 首字之前的等待文案；超过 10 秒补一句说明，但不假装知道精确阶段 */
const WaitingForModelText = React.memo(() => {
  const { t } = useTranslation("page");
  const [seconds, setSeconds] = React.useState(0);

  React.useEffect(() => {
    const timer = window.setInterval(() => setSeconds((value) => value + 1), 1000);
    return () => window.clearInterval(timer);
  }, []);

  return (
    <span className="text-muted-foreground">
      {seconds >= 10
        ? t("conversations.waiting.response_slow", { seconds })
        : t("conversations.waiting.response", { seconds })}
    </span>
  );
});

const ChatMessageNerdLineRow = React.memo(({
  message,
  alignRight,
  contextLength,
  conversationCost,
  generating = false,
}: {
  message: MessageDto;
  alignRight: boolean;
  contextLength?: number | null;
  /** 会话累计到本条消息为止的总成本（元） */
  conversationCost?: number | null;
  /** 这条消息是否还在生成：生成中占位，避免统计反复出现 */
  generating?: boolean;
}) => {
  const { t } = useTranslation("message");
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const costSetting = useSettingsStore((state) => state.settings?.costSetting);

  // 渲染延迟：消息从「生成中」翻成「已完成」的那一刻开始计时，
  // 等浏览器真的把这一帧画出来（两次 rAF）再减去后端 finishedAt，
  // 得到「模型写完 → 用户看到」的差距，用于判断卡顿到底出在哪一层
  const [renderLatencyMs, setRenderLatencyMs] = React.useState<number | null>(null);
  const wasGeneratingRef = React.useRef(generating);
  React.useEffect(() => {
    const wasGenerating = wasGeneratingRef.current;
    wasGeneratingRef.current = generating;
    if (!wasGenerating || generating || !message.finishedAt) return;

    const finishedAtMs = new Date(message.finishedAt).getTime();
    if (Number.isNaN(finishedAtMs)) return;
    requestAnimationFrame(() => {
      requestAnimationFrame(() => setRenderLatencyMs(Date.now() - finishedAtMs));
    });
  }, [generating, message.finishedAt]);

  if (!displaySetting?.showTokenUsage) return null;
  if (generating) {
    const parts = message.parts;
    const lastPart = parts[parts.length - 1];
    // 只有消息还是空的、或工具刚跑完还没开始下一步，才算「等待模型响应」；
    // 思考、输出正文、工具执行中都由内容表达进度
    const awaitingModel =
      parts.length === 0 ||
      (lastPart?.type === "tool" && lastPart.output.length > 0);
    // 占位区就是统计行的位置：高度一致（49px），完成后原位淡入统计，不会抽一下
    return (
      <div className="flex min-h-[49px] w-full items-center justify-center gap-2 text-[11px]">
        <span className="flex size-7 items-center justify-center rounded-full bg-muted">
          <LoaderCircle className="size-3.5 animate-spin text-muted-foreground" />
        </span>
        {awaitingModel ? <WaitingForModelText /> : null}
      </div>
    );
  }
  if (!message.usage) return null;

  const stats = getNerdStats(message, message.usage, contextLength);
  // 单轮成本：按当前单价估算；未配置单价时不显示
  const messageCost = isCostConfigured(costSetting)
    ? estimatedCost(stats.totalUsage, costSetting)
    : null;
  const chips: Array<{ key: string; icon: React.ReactNode; label: string }> = [];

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

  if (stats.totalDurationMs !== null) {
    chips.push({
      key: "total_duration",
      icon: <Clock3 className="size-3" />,
      label: "总耗时 " + (stats.totalDurationMs / 1000).toFixed(1) + "s",
    });
  }

  // 渲染延迟：模型写完到这一帧画出来的差距，用来判断卡顿出在后端还是前端
  if (renderLatencyMs !== null) {
    chips.push({
      key: "render",
      icon: <Timer className="size-3" />,
      label: "渲染 +" + (renderLatencyMs / 1000).toFixed(1) + "s",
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

  // 三行固定分组，与手机端一致：
  // ① 步数 / 输入 / 输出 ② 缓存 / 成本 ③ 上下文 / 首字 / 速度 / 时长
  const lineKeys: string[][] = [
    ["context", "steps", "prompt", "completion"],
    ["cache", "cost"],
    ["ttft", "speed", "duration", "total_duration", "render"],
  ];
  // 整行为空的组直接跳过，避免缓存或成本缺失时多出一行空白
  const lines = lineKeys
    .map((keys) => chips.filter((item) => keys.includes(item.key)))
    .filter((items) => items.length > 0);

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
          className="animate-in fade-in-0 flex min-h-[49px] w-full flex-col gap-0.5 rounded-md text-left text-[11px] text-muted-foreground/50 duration-300 transition-colors hover:text-muted-foreground"
          type="button"
        >
          {lines.map((items, index) => (
            <span
              className={cn(
                "flex w-full flex-wrap items-center gap-x-3 gap-y-1",
                alignRight ? "justify-end" : "justify-start",
              )}
              key={index}
            >
              {renderChips(items)}
            </span>
          ))}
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
  onQuote,
}: ChatMessageProps) => {
  const { t, i18n } = useTranslation("message");
  const isUser = message.role === "USER";
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const editedFiles = React.useMemo(() => extractEditedFiles(message), [message.parts]);
  // SNS 式分段：每段正文单独成块（头像 + 名字 + 时间），连续工具调用压成一行摘要
  const settingsEmojis = useSettingsStore((state) => state.settings?.emojis);
  const knownEmojiNames = React.useMemo(
    () => new Set((settingsEmojis ?? []).map((entry) => entry.name)),
    [settingsEmojis],
  );
  const segments = React.useMemo(
    () => buildMessageSegments(message, knownEmojiNames),
    [message, knownEmojiNames],
  );
  // SNS 式多图折叠：三张以上图片默认只显示第一张，其余用「+N」展开
  const imageOrdinalBySegment = React.useMemo(() => {
    const map = new Map<number, number>();
    let ordinal = 0;
    segments.forEach((segment, index) => {
      if (segment.kind === "text" && segment.part.type === "image") {
        map.set(index, ordinal);
        ordinal += 1;
      }
    });
    return map;
  }, [segments]);
  const totalImages = imageOrdinalBySegment.size;
  const [imagesExpanded, setImagesExpanded] = React.useState(false);
  // 右键菜单的位置：非空就渲染「引用」菜单。用自制 portal 而不是 Radix ContextMenu，
  // 因为这条消息的根节点层级很深，再包一层包装组件容易把布局改坏。
  const [quoteMenuAt, setQuoteMenuAt] = React.useState<{ x: number; y: number } | null>(null);
  // 助手消息是否套气泡：跟手机端同一个开关，未配置时默认开启
  const showAssistantBubble = !isUser && displaySetting?.showAssistantBubble !== false;
  const hasMessageContent = message.parts.some(hasRenderablePart);
  // 只有出现正文段才算「有内容」；等待首 token 时气泡里放省略号动画
  const contentSegments = React.useMemo(
    () => segments.filter((segment) => segment.kind !== "tools"),
    [segments],
  );
  const toolSteps = React.useMemo(
    () =>
      segments.flatMap((segment) =>
        segment.kind === "tools" ? segment.steps : [],
      ),
    [segments],
  );
  const hasContentSegment = contentSegments.length > 0;
  // 有思考/工具步骤说明模型已经在干活，不算「等待模型响应」
  const hasThinkingOrTools = segments.some((segment) => segment.kind === "tools");

  // 生成中也显示操作行：等待首 token 时用户要能点编辑打断并改文本
  // 工具消息（局域网注入、后台结果）没有「复制/重新生成/导出/分支」的语义，
  // 复制出来只有一行 [工具] lan_message，直接不显示操作条。
  const showActions = message.role !== "tool" && (hasContentSegment
    ? isLastMessage
      ? !loading || hasMessageContent
      : hasMessageContent
    : false);
  const citationUrlMap = React.useMemo(() => buildCitationUrlMap(message.parts), [message.parts]);
  const handleClickCitation = React.useCallback(
    (citationId: string) => {
      const url = citationUrlMap.get(citationId.trim());
      if (!url || typeof window === "undefined") return;
      window.open(url, "_blank", "noopener,noreferrer");
    },
    [citationUrlMap],
  );

  // 右键菜单「复制」：只取正文文本，和快捷操作条上的复制保持一致
  const handleCopyMessage = React.useCallback(async () => {
    const text = message.parts
      .filter((part) => part.type === "text")
      .map((part) => (part as { text: string }).text)
      .join("\n\n")
      .trim();
    if (text) await copyTextToClipboard(text);
  }, [message.parts]);

  if (message.isContextCheckpoint) {
    return <ChatMessageContextCheckpoint message={message} onEdit={onEdit} onDelete={onDelete} />;
  }

  return (
    <div
      className="flex w-full flex-col gap-1"
      data-message-role={message.role.toLowerCase()}
      data-message-loading={loading || undefined}
      onContextMenu={(event) => {
        // 始终接管右键：菜单里有复制/删除等常用操作，即使没配引用能力也值得弹
        event.preventDefault();
        setQuoteMenuAt({ x: event.clientX, y: event.clientY });
      }}
    >
      {/* 右键菜单：一层透明遮罩负责「点别处关掉」，菜单本身贴在鼠标位置 */}
      {quoteMenuAt && typeof document !== "undefined"
        ? createPortal(
            <>
              <div
                className="fixed inset-0 z-40"
                onClick={() => setQuoteMenuAt(null)}
                onContextMenu={(event) => {
                  event.preventDefault();
                  setQuoteMenuAt(null);
                }}
              />
              <div
                className="bg-popover text-popover-foreground fixed z-50 min-w-32 rounded-md border p-1 shadow-md"
                style={{ left: quoteMenuAt.x, top: quoteMenuAt.y }}
              >
                {onQuote ? (
                  <button
                    className="hover:bg-accent hover:text-accent-foreground w-full rounded-sm px-2 py-1.5 text-left text-sm"
                    onClick={() => {
                      onQuote(message);
                      setQuoteMenuAt(null);
                    }}
                    type="button"
                  >
                    引用
                  </button>
                ) : null}
                <button
                  className="hover:bg-accent hover:text-accent-foreground w-full rounded-sm px-2 py-1.5 text-left text-sm"
                  onClick={() => {
                    void handleCopyMessage();
                    setQuoteMenuAt(null);
                  }}
                  type="button"
                >
                  复制
                </button>
                {onEdit && isUser ? (
                  <button
                    className="hover:bg-accent hover:text-accent-foreground w-full rounded-sm px-2 py-1.5 text-left text-sm"
                    onClick={() => {
                      void onEdit(message);
                      setQuoteMenuAt(null);
                    }}
                    type="button"
                  >
                    编辑
                  </button>
                ) : null}
                {onRegenerate && !isUser ? (
                  <button
                    className="hover:bg-accent hover:text-accent-foreground w-full rounded-sm px-2 py-1.5 text-left text-sm"
                    onClick={() => {
                      void onRegenerate(message.id);
                      setQuoteMenuAt(null);
                    }}
                    type="button"
                  >
                    重新生成
                  </button>
                ) : null}
                {onDelete ? (
                  <button
                    className="hover:bg-accent hover:text-accent-foreground w-full rounded-sm px-2 py-1.5 text-left text-sm"
                    onClick={() => {
                      void onDelete(message.id);
                      setQuoteMenuAt(null);
                    }}
                    type="button"
                  >
                    删除
                  </button>
                ) : null}
              </div>
            </>,
            document.body,
          )
        : null}

      <WorkspaceFileProvider workspaceId={workspaceId ?? null} files={editedFiles}>
        {segments.map((segment, index) => {
          // 局域网消息：独立卡片，和手机端一致
          if (segment.kind === "lan") {
            return (
              <div
                className={cn("flex w-full", isUser ? "justify-end" : "justify-start")}
                key={"lan-" + index}
              >
                <LanMessageCard tool={segment.tool} />
              </div>
            );
          }

          // 工具段：保持时间轴上的原始位置，只显示一行摘要（点开看该段详情）
          if (segment.kind === "tools") {
            // 只有工具、没有正文的助手消息（例如被插话打断）也要有头像和名字，
            // 否则这条消息在视觉上没有归属
            // 只在「消息已结束、又没有正文」时补头（例如被插话打断）；
            // 生成中会由等待态带头像，这里再补一次会在正文出现后突然消失
            const needsHeader = !isUser && contentSegments.length === 0 && index === 0 && !loading;
            return (
              <div key={"tools-" + index} className="flex w-full flex-col gap-0.5">
                {needsHeader ? (
                  <div className="flex items-center gap-2">
                    <ChatMessageAvatar
                      message={message}
                      hasMessageContent={hasMessageContent}
                      loading={loading}
                      assistant={assistant}
                      model={model}
                    />
                    <ChatMessageName message={message} assistant={assistant} model={model} />
                  </div>
                ) : null}
                <div
                  className={cn(
                    "flex w-full",
                    // 和正文气泡对齐：让出头像列（size-12 + gap-2）
                    isUser ? "justify-end pr-14" : "justify-start pl-14",
                  )}
                >
                  <div className="min-w-0 max-w-[85%] flex-1">
                    <MessageToolsRow
                      autoOpen={
                        loading &&
                        !segments.slice(index + 1).some((item) => item.kind !== "tools")
                      }
                      loading={loading}
                      onToolApproval={onToolApproval}
                      steps={segment.steps}
                    />
                  </div>
                </div>
              </div>
            );
          }

          const imageOrdinal = imageOrdinalBySegment.get(index);
          const isImageSegment = imageOrdinal !== undefined;
          // 折叠时只保留第一张图，其余图片段直接不渲染
          if (isImageSegment && totalImages >= 3 && !imagesExpanded && imageOrdinal !== 0) {
            return null;
          }
          const showImageExpand =
            isImageSegment && totalImages >= 3 && !imagesExpanded && imageOrdinal === 0;
          const showImageCollapse =
            isImageSegment &&
            totalImages >= 3 &&
            imagesExpanded &&
            (imageOrdinal === 0 || imageOrdinal === totalImages - 1);

          const isLastContent = index === segments.length - 1;
          return (
            <div
              className={cn("flex w-full min-w-0 gap-2", isUser ? "justify-end" : "justify-start")}
              key={"segment-" + index}
            >
              {!isUser ? (
                <div className="mt-0.5 shrink-0">
                  <ChatMessageAvatar
                    message={message}
                    hasMessageContent={hasMessageContent}
                    loading={loading}
                    assistant={assistant}
                    model={model}
                  />
                </div>
              ) : null}

              <div
                className={cn(
                  "flex min-w-0 max-w-[85%] flex-col gap-0.5",
                  isUser ? "items-end" : "items-start",
                )}
              >
                <div className="flex items-baseline gap-2">
                  <ChatMessageName
                    message={message}
                    assistant={assistant}
                    model={model}
                    timestampMs={
                      isUser
                        ? // 用户消息用创建时间，跟下方操作条保持一致
                          Date.parse(message.createdAt)
                        : segment.timestamp || Date.parse(message.createdAt)
                    }
                  />

                </div>

                {/* 引用条挂在名字下方、正文上方，顺序与手机端一致 */}
                {index === segments.findIndex((segment) => segment.kind === "text") && message.replyTo ? (
                  <ReplyQuoteCard
                    alignRight={isUser}
                    onJump={() => {
                      const anchor = document.getElementById(
                        getConversationMessageAnchorId(message.replyTo!.messageId),
                      );
                      anchor?.scrollIntoView({ behavior: "smooth", block: "start" });
                    }}
                    reply={message.replyTo}
                  />
                ) : null}


                {segment.kind === "emoji" ? (
                  <EmojiImage name={segment.name} />
                ) : (
                  <div
                    data-message-bubble
                    className={cn(
                      "w-fit max-w-full text-sm",
                      isUser
                        ? "rounded-md bg-muted px-3 py-2"
                        : showAssistantBubble
                          ? "rounded-md bg-muted/60 px-3 py-2"
                          : "w-full",
                    )}
                  >
                    <MessageParts
                      parts={[segment.part]}
                      loading={loading}
                      onToolApproval={onToolApproval}
                      onClickCitation={handleClickCitation}
                    />
                  </div>
                )}

                {/* 多图折叠：第一张图后面显示 +N，展开后首尾各显示「收起」 */}
                {showImageExpand ? (
                  <button
                    className="w-fit rounded-md bg-muted px-2 py-0.5 text-xs text-primary transition-colors hover:bg-muted/70"
                    onClick={() => setImagesExpanded(true)}
                    title={t("image_part.expand_hint")}
                    type="button"
                  >
                    {t("image_part.more", { count: totalImages - 1 })}
                  </button>
                ) : null}
                {showImageCollapse ? (
                  <button
                    className="w-fit rounded-md bg-muted px-2 py-0.5 text-xs text-primary transition-colors hover:bg-muted/70"
                    onClick={() => setImagesExpanded(false)}
                    type="button"
                  >
                    {t("image_part.collapse")}
                  </button>
                ) : null}
              </div>

              {isUser ? (
                <div className="mt-0.5 shrink-0">
                  <ChatMessageAvatar
                    message={message}
                    hasMessageContent={hasMessageContent}
                    loading={loading}
                    assistant={assistant}
                    model={model}
                  />
                </div>
              ) : null}
            </div>
          );
        })}

        {/* 只要还没有正文就画等待态：最早出现、且排在工具块下方，等正文一来就撤掉 */}
        {loading && contentSegments.length === 0 ? (
          <div className="flex w-full min-w-0 justify-start gap-2" key="waiting">
            <div className="mt-0.5 shrink-0">
              <ChatMessageAvatar
                message={message}
                hasMessageContent={hasMessageContent}
                loading={loading}
                assistant={assistant}
                model={model}
              />
            </div>
            <div className="flex min-w-0 max-w-[85%] flex-col items-start gap-0.5">
              <div className="flex items-baseline gap-2">
                <ChatMessageName message={message} assistant={assistant} model={model} />
              </div>
              <div className="flex items-center gap-2">
                {/* 气泡里只留省略号动画 */}
                <div className="flex h-8 items-center gap-1.5 rounded-md bg-muted/60 px-3">
                  <span className="size-1.5 animate-bounce rounded-full bg-muted-foreground/60 [animation-delay:-0.3s]" />
                  <span className="size-1.5 animate-bounce rounded-full bg-muted-foreground/60 [animation-delay:-0.15s]" />
                  <span className="size-1.5 animate-bounce rounded-full bg-muted-foreground/60" />
                </div>
                {/* 只有还没开始思考/调工具时才算「等待模型响应」，文字放在气泡外 */}
                {hasThinkingOrTools ? null : (
                  <span className="text-[11px] text-muted-foreground/70">
                    {t("chat_message.waiting_response")}
                  </span>
                )}
              </div>
            </div>
          </div>
        ) : null}
      </WorkspaceFileProvider>

      <div className={cn("flex w-full flex-col gap-1", isUser ? "items-end" : "items-start")}>
        {showActions ? (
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
        ) : null}

        {!isUser ? <ChatMessageEditedFiles message={message} workspaceId={workspaceId} /> : null}

        <ChatMessageAnnotationsRow annotations={message.annotations} alignRight={isUser} />

        <ChatMessageNerdLineRow
          alignRight={isUser}
          contextLength={model?.contextLength}
          generating={loading}
          message={message}
          conversationCost={conversationCost}
        />
      </div>
    </div>
  );
});