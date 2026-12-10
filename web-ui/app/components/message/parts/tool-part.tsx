import * as React from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import {
  AudioLines,
  BookHeart,
  BookOpen,
  BookX,
  Check,
  Clipboard,
  Copy,
  ClipboardPaste,
  Clock3,
  Globe,
  Loader2,
  MessageCircleQuestion,
  Search,
  Send,
  Video,
  Wrench,
  X,
} from "lucide-react";

import Markdown from "~/components/markdown/markdown";
import { copyTextToClipboard } from "~/lib/clipboard";
import { Button } from "~/components/ui/button";
import { Input } from "~/components/ui/input";
import {
  Drawer,
  DrawerContent,
  DrawerDescription,
  DrawerHeader,
  DrawerTitle,
} from "~/components/ui/drawer";
import { useIsMobile } from "~/hooks/use-mobile";
import { resolveFileUrl } from "~/lib/files";
import { toolDisplayName } from "~/lib/tool-display-names";
import type {
  TextPart as UITextPart,
  ToolPart as UIToolPart,
} from "~/types";

import { ControlledChainOfThoughtStep } from "../chain-of-thought";
import { AudioPart as AudioPartRenderer } from "./audio-part";
import { ImagePart as ImagePartRenderer } from "./image-part";
import { VideoPart as VideoPartRenderer } from "./video-part";

/** 工具条展开后的最短展示时间：到点且后面已有新步骤才自动收起，避免「一闪而过」 */
const TOOL_MIN_VISIBLE_MS = 2000;

interface ToolPartProps {
  tool: UIToolPart;
  loading?: boolean;
  onToolApproval?: (toolCallId: string, approved: boolean, reason: string, answer?: string) => void | Promise<void>;
  isFirst?: boolean;
  isLast?: boolean;
}

const TOOL_NAMES = {
  SEARCH_WEB: "search_web",
  SCRAPE_WEB: "scrape_web",
  GET_TIME_INFO: "get_time_info",
  CLIPBOARD: "clipboard_tool",
  ASK_USER: "ask_user",
} as const;

// 记忆库工具：按文件读写
const MEMORY_FILE_TOOLS = {
  READ: "memory_read",
  WRITE: "memory_write",
  STR_REPLACE: "memory_str_replace",
  APPEND: "memory_append",
  DELETE: "memory_delete",
  LIST: "memory_list",
} as const;

const CLIPBOARD_ACTIONS = {
  READ: "read",
  WRITE: "write",
} as const;

function safeJsonParse(input: string): unknown {
  if (!input.trim()) return {};
  try {
    return JSON.parse(input);
  } catch {
    return {};
  }
}

function toJsonString(value: unknown): string {
  return JSON.stringify(value ?? {}, null, 2);
}

function getStringField(data: unknown, key: string): string | undefined {
  if (!data || typeof data !== "object" || Array.isArray(data)) return undefined;
  const value = (data as Record<string, unknown>)[key];
  return typeof value === "string" ? value : undefined;
}

function getArrayField(data: unknown, key: string): unknown[] {
  if (!data || typeof data !== "object" || Array.isArray(data)) return [];
  const value = (data as Record<string, unknown>)[key];
  return Array.isArray(value) ? value : [];
}

function getToolIcon(toolName: string, action?: string) {
  if (toolName === MEMORY_FILE_TOOLS.READ || toolName === MEMORY_FILE_TOOLS.LIST) return BookOpen;
  if (toolName === MEMORY_FILE_TOOLS.DELETE) return BookX;
  if (
    toolName === MEMORY_FILE_TOOLS.WRITE ||
    toolName === MEMORY_FILE_TOOLS.STR_REPLACE ||
    toolName === MEMORY_FILE_TOOLS.APPEND
  ) {
    return BookHeart;
  }

  if (toolName === TOOL_NAMES.SEARCH_WEB) return Search;
  if (toolName === TOOL_NAMES.SCRAPE_WEB) return Globe;
  if (toolName === TOOL_NAMES.GET_TIME_INFO) return Clock3;

  if (toolName === TOOL_NAMES.CLIPBOARD) {
    if (action === CLIPBOARD_ACTIONS.WRITE) return ClipboardPaste;
    return Clipboard;
  }

  if (toolName === TOOL_NAMES.ASK_USER) return MessageCircleQuestion;

  return Wrench;
}

export function getToolTitle(
  toolName: string,
  args: unknown,
  t: TFunction,
  language: string,
): string {
  const action = getStringField(args, "action");

  if (toolName === MEMORY_FILE_TOOLS.READ) return t("tool_part.memory_read");
  if (toolName === MEMORY_FILE_TOOLS.LIST) return t("tool_part.memory_list");
  if (toolName === MEMORY_FILE_TOOLS.DELETE) return t("tool_part.memory_delete");
  if (toolName === MEMORY_FILE_TOOLS.WRITE && getStringField(args, "if_version") === "new") {
    return t("tool_part.memory_create");
  }
  if (
    toolName === MEMORY_FILE_TOOLS.WRITE ||
    toolName === MEMORY_FILE_TOOLS.STR_REPLACE ||
    toolName === MEMORY_FILE_TOOLS.APPEND
  ) {
    return t("tool_part.memory_edit");
  }

  if (toolName === TOOL_NAMES.SEARCH_WEB) {
    const query = getStringField(args, "query") ?? "";
    return query ? t("tool_part.search_web_with_query", { query }) : t("tool_part.search_web");
  }

  if (toolName === TOOL_NAMES.SCRAPE_WEB) return t("tool_part.scrape_web");
  if (toolName === TOOL_NAMES.GET_TIME_INFO) return t("tool_part.get_time_info");

  if (toolName === TOOL_NAMES.CLIPBOARD) {
    if (action === CLIPBOARD_ACTIONS.READ) return t("tool_part.clipboard_read");
    if (action === CLIPBOARD_ACTIONS.WRITE) return t("tool_part.clipboard_write");
  }

  if (toolName === TOOL_NAMES.ASK_USER) return t("tool_part.ask_user_title");

  // 后台任务：note 与 title 语义重复，已合并成 title（旧记录只有 note，这里回退兼容）
  if (toolName === "bg_wait") {
    const waitTitle = (getStringField(args, "title") ?? getStringField(args, "note"))?.trim();
    if (waitTitle) {
      return toolDisplayName(toolName, args, language) + " · " + waitTitle.slice(0, 24);
    }
  }
  if (toolName === "bg_start") {
    const raw =
      getStringField(args, "title") ??
      getStringField(args, "note") ??
      getStringField(args, "command") ??
      getStringField(args, "prompt") ??
      "";
    const short = raw.split("\n")[0]?.trim().slice(0, 24);
    const base = toolDisplayName(toolName, args, language);
    return short ? base + " · " + short : base;
  }

  // 未命中专用翻译时用与手机端一致的中文映射；非中文环境会转成可读的英文名
  return toolDisplayName(toolName, args, language);
}

function JsonBlock({ value }: { value: unknown }) {
  const [copied, setCopied] = React.useState(false);
  const text = React.useMemo(() => toJsonString(value), [value]);

  // 工具参数与结果都走这里，复制按钮一起覆盖
  const handleCopy = React.useCallback(async () => {
    await copyTextToClipboard(text);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1500);
  }, [text]);

  return (
    <div className="relative">
      <button
        className="absolute top-1.5 right-1.5 rounded p-1 text-muted-foreground transition-colors hover:bg-muted hover:text-foreground"
        onClick={() => void handleCopy()}
        title="复制"
        type="button"
      >
        {copied ? <Check className="size-3.5" /> : <Copy className="size-3.5" />}
      </button>
      <pre className="max-h-64 overflow-auto rounded-md border bg-muted/30 p-3 pr-9 text-xs">
        {text}
      </pre>
    </div>
  );
}

function SearchWebPreview({ args, content }: { args: unknown; content: unknown }) {
  const { t } = useTranslation("message");
  const query = getStringField(args, "query") ?? "";
  const answer = getStringField(content, "answer");
  const items = getArrayField(content, "items");

  return (
    <div className="space-y-3">
      <div className="text-sm">
        {t("tool_part.search_query_label", { query: query || t("tool_part.empty") })}
      </div>
      {answer && (
        <div className="rounded-lg border bg-primary/5 p-3">
          <Markdown content={answer} className="text-sm" />
        </div>
      )}

      {items.length > 0 ? (
        <div className="space-y-2">
          {items.map((item, index) => {
            if (!item || typeof item !== "object" || Array.isArray(item)) {
              return null;
            }

            const record = item as Record<string, unknown>;
            const url = typeof record.url === "string" ? record.url : "";
            const title = typeof record.title === "string" ? record.title : "";
            const text = typeof record.text === "string" ? record.text : "";

            if (!url) return null;

            return (
              <a
                key={`${url}-${index}`}
                className="block rounded-lg border border-muted bg-card p-3 hover:bg-muted/40"
                href={url}
                rel="noreferrer"
                target="_blank"
              >
                <div className="line-clamp-1 font-medium text-sm">{title || url}</div>
                {text && (
                  <div className="mt-1 line-clamp-3 text-muted-foreground text-xs">{text}</div>
                )}
                <div className="mt-2 line-clamp-1 text-primary text-xs">{url}</div>
              </a>
            );
          })}
        </div>
      ) : (
        <JsonBlock value={content} />
      )}
    </div>
  );
}

function ScrapeWebPreview({ content }: { content: unknown }) {
  const urls = getArrayField(content, "urls");

  if (urls.length === 0) {
    return <JsonBlock value={content} />;
  }

  return (
    <div className="space-y-3">
      {urls.map((item, index) => {
        if (!item || typeof item !== "object" || Array.isArray(item)) {
          return null;
        }

        const record = item as Record<string, unknown>;
        const url = typeof record.url === "string" ? record.url : "";
        const text = typeof record.content === "string" ? record.content : "";

        return (
          <div key={`${url}-${index}`} className="space-y-2 rounded-lg border p-3">
            <div className="line-clamp-1 text-muted-foreground text-xs">{url}</div>
            <div className="rounded-md border bg-muted/20 p-2">
              <Markdown content={text} className="text-sm" />
            </div>
          </div>
        );
      })}
    </div>
  );
}

interface AskUserQuestion {
  id: string;
  question: string;
  options: string[];
  selectionType: "text" | "single" | "multi";
}

function parseAskUserQuestions(args: unknown): AskUserQuestion[] {
  try {
    const questions = getArrayField(args, "questions");
    return questions
      .map((q) => {
        if (!q || typeof q !== "object" || Array.isArray(q)) return null;
        const record = q as Record<string, unknown>;
        const id = typeof record.id === "string" ? record.id : "";
        const question = typeof record.question === "string" ? record.question : "";
        if (!id || !question) return null;
        const rawOptions = Array.isArray(record.options) ? record.options : [];
        const options = rawOptions.filter((o): o is string => typeof o === "string");
        const selectionType: AskUserQuestion["selectionType"] =
          record.selection_type === "single" || record.selection_type === "multi"
            ? record.selection_type
            : "text";
        return { id, question, options, selectionType } satisfies AskUserQuestion;
      })
      .filter((q): q is AskUserQuestion => q !== null);
  } catch {
    return [];
  }
}

function AskUserToolStep({
  tool,
  loading,
  onToolApproval,
  isFirst,
  isLast,
}: ToolPartProps) {
  const { t } = useTranslation("message");
  const [expanded, setExpanded] = React.useState(true);

  const args = React.useMemo(() => safeJsonParse(tool.input), [tool.input]);
  const questions = React.useMemo(() => parseAskUserQuestions(args), [args]);
  const [answers, setAnswers] = React.useState<Record<string, string>>({});
  const [multiAnswers, setMultiAnswers] = React.useState<Record<string, string[]>>({});

  const isPending = tool.output.length === 0 && tool.approvalState.type === "pending";
  const isAnswered = tool.approvalState.type === "answered";

  const firstQuestion = questions[0]?.question ?? "...";
  const title =
    questions.length <= 1
      ? firstQuestion
      : t("tool_part.ask_user_questions_count", { count: questions.length });

  const getAnswer = (q: AskUserQuestion): string => {
    const text = answers[q.id] ?? "";
    return q.selectionType === "multi"
      ? [...(multiAnswers[q.id] ?? []), ...(text.trim() ? [text] : [])].join(", ")
      : text;
  };
  const allAnswered = questions.length > 0 && questions.every((q) => getAnswer(q).trim());

  const handleSubmit = () => {
    if (!onToolApproval || !allAnswered) return;
    const payload = JSON.stringify({
      answers: Object.fromEntries(questions.map((q) => [q.id, getAnswer(q)])),
    });
    void onToolApproval(tool.toolCallId, true, "", payload);
  };

  const setAnswer = (questionId: string, value: string) => {
    setAnswers((prev) => ({ ...prev, [questionId]: value }));
  };

  const toggleOption = (questionId: string, option: string) => {
    setMultiAnswers((prev) => {
      const selected = prev[questionId] ?? [];
      return {
        ...prev,
        [questionId]: selected.includes(option)
          ? selected.filter((value) => value !== option)
          : [...selected, option],
      };
    });
  };

  // Parse answered state for display
  const answeredValues = React.useMemo(() => {
    if (tool.approvalState.type !== "answered") return {};
    try {
      const parsed = JSON.parse(tool.approvalState.answer) as { answers?: Record<string, string> };
      return parsed.answers ?? {};
    } catch {
      return {};
    }
  }, [tool.approvalState]);

  return (
    <ControlledChainOfThoughtStep
      expanded={expanded}
      onExpandedChange={setExpanded}
      isFirst={isFirst}
      isLast={isLast}
      icon={
        loading ? (
          <Loader2 className="h-4 w-4 animate-spin text-primary" />
        ) : (
          <MessageCircleQuestion className="h-4 w-4 text-primary" />
        )
      }
      label={<span className="text-foreground line-clamp-2 text-sm font-medium">{title}</span>}
    >
      <div className="space-y-3 w-full">
        {questions.map((q) => (
          <div key={q.id} className="space-y-1.5">
            {questions.length > 1 && (
              <div className="text-sm text-foreground">{q.question}</div>
            )}

            {isPending && onToolApproval ? (
              <>
                {q.options.length > 0 && (
                  <div className="flex flex-wrap gap-1.5">
                    {q.options.map((option) => (
                      <button
                        key={option}
                        type="button"
                        aria-pressed={q.selectionType === "multi"
                          ? (multiAnswers[q.id] ?? []).includes(option)
                          : answers[q.id] === option}
                        onClick={() => q.selectionType === "multi"
                          ? toggleOption(q.id, option)
                          : setAnswer(q.id, option)}
                        className={`rounded-full border px-3 py-1 text-xs transition-colors ${
                          (q.selectionType === "multi"
                            ? (multiAnswers[q.id] ?? []).includes(option)
                            : answers[q.id] === option)
                            ? "border-primary bg-primary/10 text-primary"
                            : "border-muted-foreground/30 text-muted-foreground hover:border-primary/50"
                        }`}
                      >
                        {option}
                      </button>
                    ))}
                  </div>
                )}
                <Input
                  value={answers[q.id] ?? ""}
                  onChange={(e) => setAnswer(q.id, e.target.value)}
                  placeholder={q.question}
                  className="text-sm"
                  onKeyDown={(e) => {
                    if (e.key === "Enter" && !e.shiftKey && allAnswered) {
                      e.preventDefault();
                      handleSubmit();
                    }
                  }}
                />
              </>
            ) : isAnswered ? (
              <div className="text-sm text-primary">
                {answeredValues[q.id] ?? tool.approvalState.type === "answered" ? answeredValues[q.id] || "" : ""}
              </div>
            ) : null}
          </div>
        ))}

        {isPending && onToolApproval && (
          <div className="flex justify-end">
            <Button
              size="sm"
              variant="secondary"
              disabled={!allAnswered}
              onClick={handleSubmit}
            >
              <Send className="mr-1.5 h-3.5 w-3.5" />
              {t("tool_part.ask_user_submit")}
            </Button>
          </div>
        )}
      </div>
    </ControlledChainOfThoughtStep>
  );
}

/**
 * 分发壳：本身不调用任何 hook。
 *
 * 原来在同一个组件里「先判断 ASK_USER 直接 return，再开始 useTranslation/useState」，
 * 一旦这个实例被复用成另一种工具（工具流折叠时下标 key 会换内容），hooks 数量就对不上，
 * 直接抛 React #310。现在分支与 hooks 分离到两个组件里，顺序恒定。
 */
export function ToolPart(props: ToolPartProps) {
  if (props.tool.toolName === TOOL_NAMES.ASK_USER) {
    return (
      <AskUserToolStep
        tool={props.tool}
        loading={props.loading ?? false}
        onToolApproval={props.onToolApproval}
        isFirst={props.isFirst}
        isLast={props.isLast}
      />
    );
  }
  return <ToolPartContent {...props} />;
}

function ToolPartContent({
  tool,
  loading = false,
  onToolApproval,
  isFirst,
  isLast,
}: ToolPartProps) {
  const { t, i18n } = useTranslation("message");
  const isMobile = useIsMobile();
  const [expanded, setExpanded] = React.useState(true);
  const [drawerOpen, setDrawerOpen] = React.useState(false);

  // 自动收起：后面又来新步骤（isLast === false）时，至少完整显示 [MIN_VISIBLE_MS] 再收起。
  // 否则一串工具会把输入输出全铺开，正文被一路往下推；最后一步保持展开，
  // 等正文出现、整条思考链收成摘要时统一收。
  const expandedSinceRef = React.useRef(Date.now());
  React.useEffect(() => {
    if (isLast !== false) return;
    const elapsed = Date.now() - expandedSinceRef.current;
    const timer = window.setTimeout(
      () => setExpanded(false),
      Math.max(0, TOOL_MIN_VISIBLE_MS - elapsed),
    );
    return () => window.clearTimeout(timer);
  }, [isLast]);

  const args = React.useMemo(() => safeJsonParse(tool.input), [tool.input]);

  const outputText = React.useMemo(
    () =>
      tool.output
        .filter((part): part is UITextPart => part.type === "text")
        .map((part) => part.text)
        .join("\n"),
    [tool.output],
  );

  const outputContent = React.useMemo(() => safeJsonParse(outputText), [outputText]);

  const hasMediaOutput = React.useMemo(
    () => tool.output.some((p) => p.type === "image" || p.type === "video" || p.type === "audio"),
    [tool.output],
  );

  const title = getToolTitle(tool.toolName, args, t, i18n.language);
  // 本地执行耗时：只有记录了起止时间才算得出来
  const durationLabel = React.useMemo(() => {
    if (!tool.startedAt || !tool.finishedAt) return null;
    const ms = Date.parse(tool.finishedAt) - Date.parse(tool.startedAt);
    if (!Number.isFinite(ms) || ms < 0) return null;
    return ms < 1000 ? ms + "ms" : (ms / 1000).toFixed(1) + "s";
  }, [tool.startedAt, tool.finishedAt]);
  const isPending = tool.output.length === 0 && tool.approvalState.type === "pending";
  const isDenied = tool.approvalState.type === "denied";
  const deniedReason =
    tool.approvalState.type === "denied" ? (tool.approvalState.reason ?? "") : "";
  const isExecuted = tool.output.length > 0;

  const hasExtraContent =
    (tool.toolName === TOOL_NAMES.SEARCH_WEB &&
      (Boolean(getStringField(outputContent, "answer")) ||
        getArrayField(outputContent, "items").length > 0)) ||
    (tool.toolName === TOOL_NAMES.SCRAPE_WEB && Boolean(getStringField(args, "url"))) ||
    isDenied ||
    hasMediaOutput;

  const canOpenDrawer = isPending || isExecuted;
  const Icon = getToolIcon(tool.toolName, getStringField(args, "action"));

  // 原位预览（与手机端同款）：输入参数和输出结果各压到几行直接显示，
  // 完整内容仍然点这一行开浮窗，不用为了看一眼参数先点开弹窗。
  const inputPreview = React.useMemo(() => toJsonString(args), [args]);
  const outputPreview = React.useMemo(() => {
    if (!isExecuted) return "";
    const raw = outputText.trim();
    if (!raw) return "";
    return raw.length > 600 ? raw.slice(0, 600) + " …" : raw;
  }, [isExecuted, outputText]);

  const handleApprove = async (event: React.MouseEvent<HTMLButtonElement>) => {
    event.stopPropagation();
    if (!onToolApproval) return;
    await onToolApproval(tool.toolCallId, true, "");
  };

  const handleDeny = async (event: React.MouseEvent<HTMLButtonElement>) => {
    event.stopPropagation();
    if (!onToolApproval) return;
    const reason = window.prompt(t("tool_part.deny_reason_prompt"), "");
    if (reason === null) return;
    await onToolApproval(tool.toolCallId, false, reason);
  };

  return (
    <>
      <ControlledChainOfThoughtStep
        expanded={expanded}
        onExpandedChange={setExpanded}
        isFirst={isFirst}
        isLast={isLast}
        icon={
          loading ? (
            <Loader2 className="h-4 w-4 animate-spin text-primary" />
          ) : (
            <Icon className="h-4 w-4 text-primary" />
          )
        }
        label={
          <span className="text-foreground line-clamp-2 text-sm font-medium">
            {title}
            {durationLabel ? (
              <span className="ml-2 text-muted-foreground text-xs">{durationLabel}</span>
            ) : null}
          </span>
        }
        extra={
          isPending && onToolApproval ? (
            <div className="flex items-center gap-1">
              <Button onClick={handleDeny} size="icon-xs" type="button" variant="secondary">
                <X className="h-3.5 w-3.5" />
              </Button>
              <Button onClick={handleApprove} size="icon-xs" type="button" variant="secondary">
                <Check className="h-3.5 w-3.5" />
              </Button>
            </div>
          ) : undefined
        }
        onClick={canOpenDrawer ? () => setDrawerOpen(true) : undefined}
      >
        <div className="space-y-2">
          <div>
            <div className="mb-1 text-muted-foreground text-xs">
              {t("tool_part.parameters")}
            </div>
            <pre className="max-h-20 overflow-hidden rounded-md border bg-muted/30 p-2 text-[11px] leading-relaxed whitespace-pre-wrap break-all">
              {inputPreview}
            </pre>
          </div>
          {outputPreview ? (
            <div>
              <div className="mb-1 text-muted-foreground text-xs">{t("tool_part.result")}</div>
              <pre className="max-h-24 overflow-hidden rounded-md border bg-muted/30 p-2 text-[11px] leading-relaxed whitespace-pre-wrap break-all">
                {outputPreview}
              </pre>
            </div>
          ) : null}
          {hasExtraContent && (
          <div className="space-y-1">
            {tool.toolName === TOOL_NAMES.SEARCH_WEB && getStringField(outputContent, "answer") && (
              <div className="line-clamp-3 text-muted-foreground text-xs">
                {getStringField(outputContent, "answer")}
              </div>
            )}

            {tool.toolName === TOOL_NAMES.SEARCH_WEB &&
              getArrayField(outputContent, "items").length > 0 && (
                <div className="text-muted-foreground text-xs">
                  {t("tool_part.search_results_count", {
                    count: getArrayField(outputContent, "items").length,
                  })}
                </div>
              )}

            {tool.toolName === TOOL_NAMES.SCRAPE_WEB && getStringField(args, "url") && (
              <div className="line-clamp-2 text-muted-foreground text-xs">
                {getStringField(args, "url")}
              </div>
            )}

            {isDenied && (
              <div className="text-destructive text-xs">
                {deniedReason
                  ? t("tool_part.denied_with_reason", { reason: deniedReason })
                  : t("tool_part.denied")}
              </div>
            )}

            {hasMediaOutput && (
              <div className="flex flex-wrap gap-1">
                {tool.output.map((part, i) => {
                  if (part.type === "image") {
                    return (
                      <img
                        key={i}
                        alt=""
                        className="h-16 w-auto rounded border border-muted object-contain"
                        src={resolveFileUrl(part.url)}
                      />
                    );
                  }
                  if (part.type === "video") {
                    return (
                      <span
                        key={i}
                        className="inline-flex items-center gap-1 rounded border border-muted bg-muted/30 px-2 py-1 text-muted-foreground text-xs"
                      >
                        <Video className="h-3 w-3" />
                        video
                      </span>
                    );
                  }
                  if (part.type === "audio") {
                    return (
                      <span
                        key={i}
                        className="inline-flex items-center gap-1 rounded border border-muted bg-muted/30 px-2 py-1 text-muted-foreground text-xs"
                      >
                        <AudioLines className="h-3 w-3" />
                        audio
                      </span>
                    );
                  }
                  return null;
                })}
              </div>
            )}
          </div>
        )}
        </div>
      </ControlledChainOfThoughtStep>

      {/* 中央浮窗：输入与结果都在里面，点浮窗外任意位置关闭（不再挤在侧边抽屉） */}
      {drawerOpen ? (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          onClick={() => setDrawerOpen(false)}
        >
          <div
            className="bg-background flex max-h-[85vh] w-full max-w-2xl flex-col overflow-hidden rounded-xl border shadow-lg"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="border-b px-4 py-3">
              <div className="text-sm font-medium">{title}</div>
              <div className="text-muted-foreground text-xs">
                {t("tool_part.tool_name_label", { toolName: tool.toolName })}
              </div>
            </div>
            <div className="flex-1 min-h-0 space-y-4 overflow-y-auto px-4 py-3">
            {tool.toolName === TOOL_NAMES.SEARCH_WEB && isExecuted ? (
              <SearchWebPreview args={args} content={outputContent} />
            ) : tool.toolName === TOOL_NAMES.SCRAPE_WEB && isExecuted ? (
              <ScrapeWebPreview content={outputContent} />
            ) : (
              <div className="space-y-3">
                <div>
                  <div className="mb-1 text-muted-foreground text-xs">
                    {t("tool_part.parameters")}
                  </div>
                  <JsonBlock value={args} />
                </div>
                {isExecuted && (
                  <div className="space-y-2">
                    <div className="mb-1 text-muted-foreground text-xs">
                      {t("tool_part.result")}
                    </div>
                    {tool.output.map((part, i) => {
                      if (part.type === "text") {
                        let parsed: unknown;
                        try {
                          parsed = JSON.parse(part.text);
                        } catch {
                          parsed = part.text;
                        }
                        return <JsonBlock key={i} value={parsed} />;
                      }
                      if (part.type === "image") return <ImagePartRenderer key={i} url={part.url} />;
                      if (part.type === "video") return <VideoPartRenderer key={i} url={part.url} />;
                      if (part.type === "audio") return <AudioPartRenderer key={i} url={part.url} />;
                      return null;
                    })}
                  </div>
                )}
                {!isExecuted && (
                  <div className="text-muted-foreground text-sm">{t("tool_part.not_executed")}</div>
                )}
              </div>
            )}
            </div>
            <div className="border-t px-4 py-2 text-right">
              <Button size="sm" variant="ghost" type="button" onClick={() => setDrawerOpen(false)}>
                {t("common:close")}
              </Button>
            </div>
          </div>
        </div>
      ) : null}
    </>
  );
}
