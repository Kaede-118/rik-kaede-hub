import * as React from "react";

import { useNavigate, useParams } from "react-router";

import {
  ConversationQuickJump,
  getConversationMessageAnchorId,
} from "~/components/conversation-quick-jump";
import { BackgroundTasksButton } from "~/components/background-tasks";
import {
  BridgeStatusBanner,
  markBridgeAlive,
  markBridgeDown,
} from "~/components/bridge-status-banner";
import { WebuiSettingsButton } from "~/components/webui-settings";
import { ConversationSidebar } from "~/components/conversation-sidebar";
import {
  Conversation,
  ConversationContent,
  ConversationEmptyState,
  ConversationScrollButton,
  ConversationScrollContext,
} from "~/components/extended/conversation";
import { ChatInput } from "~/components/input/chat-input";
import { QueuedMessagesBar } from "~/components/input/queued-messages-bar";
import { ChatMessage } from "~/components/message/chat-message";
import { MessageErrorBoundary } from "~/components/message/message-error-boundary";
import { Button } from "~/components/ui/button";
import { Drawer, DrawerContent } from "~/components/ui/drawer";
import { ResizableHandle, ResizablePanel, ResizablePanelGroup } from "~/components/ui/resizable";
import { TypingIndicator } from "~/components/ui/typing-indicator";
import { SidebarInset, SidebarProvider, SidebarTrigger } from "~/components/ui/sidebar";
import { useIsMobile } from "~/hooks/use-mobile";
import { toConversationSummaryUpdate, useConversationList } from "~/hooks/use-conversation-list";
import { useCurrentAssistant } from "~/hooks/use-current-assistant";
import { useFolders } from "~/hooks/use-folders";
import { useCurrentModel } from "~/hooks/use-current-model";
import { estimatedCost, isCostConfigured } from "~/lib/cost";
import { getAssistantDisplayName, getModelDisplayName } from "~/lib/display";
import { playReplyFinishedSound } from "~/lib/sound";
import { convertConversationToMarkdown, downloadMarkdown } from "~/lib/export-markdown";
import { cn } from "~/lib/utils";
import api, { sse } from "~/services/api";
import { useChatInputStore, useAppStore } from "~/stores";
import { buildReplyRef, getQuoteTarget, setQuoteTarget, useQuoteTarget } from "~/stores/reply-quote";
import { WorkbenchHost } from "~/components/workbench/workbench-host";
import {
  useWorkbench,
  useWorkbenchController,
  WorkbenchProvider,
} from "~/components/workbench/workbench-context";
import {
  type ConversationDto,
  type MessageNodeDto,
  type MessageDto,
  type ConversationNodeUpdateEventDto,
  type ConversationErrorEventDto,
  type ConversationSnapshotEventDto,
  type ProviderModel,
  type Settings,
  type UIMessagePart,
} from "~/types";
import { ChevronUp, Loader2, MessageSquare } from "lucide-react";
import Logo from "~/components/logo";
import type { PanelImperativeHandle } from "react-resizable-panels";
import { useTranslation } from "react-i18next";
import { toast } from "sonner";
import { v4 as uuidv4 } from "uuid";
import i18n from "~/i18n";

type ConversationStreamEvent =
  | ConversationSnapshotEventDto
  | ConversationNodeUpdateEventDto
  | ConversationErrorEventDto;

interface SelectedNodeMessage {
  node: MessageNodeDto;
  message: MessageNodeDto["messages"][number];
}
type ConversationSummaryUpdater = (update: ReturnType<typeof toConversationSummaryUpdate>) => void;

const EDIT_DRAFT_ATTACHMENT_MARK = "__from_message_attachment";
const EDIT_DRAFT_SOURCE_INDEX = "__from_message_source_index";
const EMPTY_INPUT_ATTACHMENTS: UIMessagePart[] = [];
const EMPTY_SUGGESTIONS: string[] = [];

interface EditDraft {
  text: string;
  attachments: UIMessagePart[];
  sourceParts: UIMessagePart[];
  textPartIndex: number | null;
}

interface EditingSession {
  messageId: string;
  sourceParts: UIMessagePart[];
  textPartIndex: number | null;
}

function createHomeDraftId() {
  return `home-${uuidv4()}`;
}

function truncatePreviewText(value: string, maxLength = 48): string {
  if (value.length <= maxLength) {
    return value;
  }

  return `${value.slice(0, maxLength)}...`;
}

function getQuickJumpPreview(
  message: MessageDto,
  t: (key: string, options?: Record<string, unknown>) => string,
): string {
  const textPreview = message.parts
    .filter((part): part is Extract<UIMessagePart, { type: "text" }> => part.type === "text")
    .map((part) => part.text.trim())
    .find((text) => text.length > 0);

  if (textPreview) {
    return truncatePreviewText(textPreview.replace(/\s+/g, " "));
  }

  const fallbackPart = message.parts.find(Boolean);
  if (!fallbackPart) return t("conversations.preview.empty_message");

  switch (fallbackPart.type) {
    case "image":
      return t("conversations.preview.image");
    case "video":
      return t("conversations.preview.video");
    case "audio":
      return t("conversations.preview.audio");
    case "document":
      return fallbackPart.fileName.trim().length > 0
        ? t("conversations.preview.document_with_name", {
            name: truncatePreviewText(fallbackPart.fileName.trim(), 32),
          })
        : t("conversations.preview.document");
    case "reasoning":
      return fallbackPart.reasoning.trim().length > 0
        ? truncatePreviewText(fallbackPart.reasoning.trim().replace(/\s+/g, " "))
        : t("conversations.preview.thinking");
    case "tool":
      return fallbackPart.toolName.trim().length > 0
        ? t("conversations.preview.tool_with_name", {
            name: truncatePreviewText(fallbackPart.toolName.trim(), 32),
          })
        : t("conversations.preview.tool_call");
    case "text":
      return t("conversations.preview.empty_message");
  }
}

function isAttachmentPart(
  part: UIMessagePart,
): part is Extract<UIMessagePart, { type: "image" | "video" | "audio" | "document" }> {
  return (
    part.type === "image" ||
    part.type === "video" ||
    part.type === "audio" ||
    part.type === "document"
  );
}

function getLastTextPartIndex(parts: UIMessagePart[]): number | null {
  for (let index = parts.length - 1; index >= 0; index -= 1) {
    if (parts[index]?.type === "text") {
      return index;
    }
  }

  return null;
}

function getDraftSourceIndex(part: UIMessagePart): number | null {
  const value = part.metadata?.[EDIT_DRAFT_SOURCE_INDEX];
  return typeof value === "number" ? value : null;
}

function toEditDraft(message: MessageDto): EditDraft | null {
  const textPartIndex = getLastTextPartIndex(message.parts);
  const text =
    textPartIndex !== null && message.parts[textPartIndex]?.type === "text"
      ? message.parts[textPartIndex].text
      : "";

  const attachments = message.parts.flatMap((part, index) => {
    if (!isAttachmentPart(part)) return [];

    return [
      {
        ...part,
        metadata: {
          ...part.metadata,
          [EDIT_DRAFT_ATTACHMENT_MARK]: true,
          [EDIT_DRAFT_SOURCE_INDEX]: index,
        },
      },
    ];
  });

  if (text.trim().length === 0 && attachments.length === 0) {
    return null;
  }

  return {
    text,
    attachments,
    sourceParts: message.parts,
    textPartIndex,
  };
}

function shouldDeleteAttachmentFileOnRemove(part: UIMessagePart): boolean {
  if (!part.metadata) return true;

  return part.metadata[EDIT_DRAFT_ATTACHMENT_MARK] !== true;
}

function stripEditDraftMetadata(parts: UIMessagePart[]): UIMessagePart[] {
  return parts.map((part) => {
    if (!part.metadata) {
      return part;
    }

    const hasEditMark =
      EDIT_DRAFT_ATTACHMENT_MARK in part.metadata || EDIT_DRAFT_SOURCE_INDEX in part.metadata;
    if (!hasEditMark) {
      return part;
    }

    const nextMetadata = { ...part.metadata };
    delete nextMetadata[EDIT_DRAFT_ATTACHMENT_MARK];
    delete nextMetadata[EDIT_DRAFT_SOURCE_INDEX];

    return {
      ...part,
      metadata: Object.keys(nextMetadata).length > 0 ? nextMetadata : undefined,
    };
  });
}

function buildEditedParts(session: EditingSession, draftParts: UIMessagePart[]): UIMessagePart[] {
  const textPart = draftParts.find(
    (part): part is Extract<UIMessagePart, { type: "text" }> => part.type === "text",
  );
  const editedText = textPart?.text ?? "";

  const retainedAttachmentIndexes = new Set<number>();
  const appendedAttachments: UIMessagePart[] = [];

  draftParts.forEach((part) => {
    if (!isAttachmentPart(part)) return;

    if (part.metadata?.[EDIT_DRAFT_ATTACHMENT_MARK] === true) {
      const sourceIndex = getDraftSourceIndex(part);
      if (sourceIndex !== null) {
        retainedAttachmentIndexes.add(sourceIndex);
      }
      return;
    }

    appendedAttachments.push(part);
  });

  const preservedParts: UIMessagePart[] = [];

  session.sourceParts.forEach((part, index) => {
    if (session.textPartIndex !== null && index === session.textPartIndex && part.type === "text") {
      preservedParts.push({ ...part, text: editedText });
      return;
    }

    if (isAttachmentPart(part)) {
      if (retainedAttachmentIndexes.has(index)) {
        preservedParts.push(part);
      }
      return;
    }

    preservedParts.push(part);
  });

  if (session.textPartIndex === null && textPart && textPart.text.trim().length > 0) {
    return [textPart, ...preservedParts, ...appendedAttachments];
  }

  return [...preservedParts, ...appendedAttachments];
}

function applyNodeUpdate(
  conversation: ConversationDto,
  event: ConversationNodeUpdateEventDto,
): ConversationDto {
  if (conversation.id !== event.conversationId) {
    return conversation;
  }

  const nextNodes = [...conversation.messages];
  const indexById = nextNodes.findIndex((node) => node.id === event.nodeId);
  const targetIndex = indexById >= 0 ? indexById : event.nodeIndex;

  if (targetIndex < 0) {
    return conversation;
  }

  if (targetIndex < nextNodes.length) {
    nextNodes[targetIndex] = event.node;
  } else if (targetIndex === nextNodes.length) {
    nextNodes.push(event.node);
  } else {
    return conversation;
  }

  return {
    ...conversation,
    messages: nextNodes,
    updateAt: event.updateAt,
    isGenerating: event.isGenerating,
  };
}

function useConversationDetail(activeId: string | null, updateSummary: ConversationSummaryUpdater) {
  const { t } = useTranslation("page");
  const [detail, setDetail] = React.useState<ConversationDto | null>(null);
  // node_update 生成时非常密集（近似每 token 一条），逐条 setDetail 会让整棵消息树
  // 每个 token 重新渲染，Markdown 再解析一遍，看起来就「每秒挤出十个字」。
  // 这里先攒起来合并应用：单次渲染的成本不随频率变，但更新越密、总占用越高，
  // 帧率就越不稳。200ms 是在「文字仍连贯」和「主线程不被压满」之间取的档。
  const FLUSH_INTERVAL_MS = 50;
  const pendingUpdatesRef = React.useRef<Array<Parameters<typeof applyNodeUpdate>[1]>>([]);
  const flushTimerRef = React.useRef<number | null>(null);
  const flushNodeUpdates = React.useCallback(() => {
    flushTimerRef.current = null;
    const updates = pendingUpdatesRef.current;
    pendingUpdatesRef.current = [];
    if (updates.length === 0) return;
    setDetail((prev) => {
      if (!prev) return prev;
      let next = prev;
      for (const update of updates) {
        const applied = applyNodeUpdate(next, update);
        if (applied !== next) next = applied;
      }
      if (next === prev) return prev;
      if (prev.isGenerating !== next.isGenerating) {
        updateSummary(toConversationSummaryUpdate(next));
      }
      return next;
    });
  }, [updateSummary]);
  const enqueueNodeUpdate = React.useCallback(
    (update: Parameters<typeof applyNodeUpdate>[1]) => {
      pendingUpdatesRef.current.push(update);
      if (flushTimerRef.current !== null) return;
      flushTimerRef.current = window.setTimeout(flushNodeUpdates, FLUSH_INTERVAL_MS);
    },
    [flushNodeUpdates],
  );
  const [detailLoading, setDetailLoading] = React.useState(false);
  const [detailError, setDetailError] = React.useState<string | null>(null);

  const resetDetail = React.useCallback(() => {
    setDetail(null);
    setDetailError(null);
    setDetailLoading(false);
  }, []);

  /**
   * 发送消息后本地先把 isGenerating 置 true。
   *
   * 服务端的 generation job 启动后会通过 SSE 推一次状态，但 POST 返回与首个 SSE
   * 事件之间仍有空档；这段时间界面必须已经显示「等待模型响应」，否则用户会以为
   * WebUI 卡住了。SSE 到达后以服务端状态为准。
   */
  // 发送/编辑后本地先进入生成态，但服务端 SSE 可能还推一次旧的 isGenerating=false。
  // 用这个标记把那次旧状态挡掉：否则界面会「生成中 → 空闲 → 生成中」闪一下，
  // 而中间那次 true→false 会被完成音效逻辑当成真正生成结束。
  const [optimisticGenerating, setOptimisticGenerating] = React.useState(false);
  const optimisticGeneratingRef = React.useRef(false);

  const clearOptimisticGenerating = React.useCallback(() => {
    if (!optimisticGeneratingRef.current) return;
    optimisticGeneratingRef.current = false;
    setOptimisticGenerating(false);
  }, []);

  const markGenerating = React.useCallback(() => {
    optimisticGeneratingRef.current = true;
    setOptimisticGenerating(true);
    setDetail((prev) => (prev ? { ...prev, isGenerating: true } : prev));
  }, []);

  React.useEffect(() => {
    if (!activeId) {
      resetDetail();
      return;
    }

    let mounted = true;
    setDetailLoading(true);
    setDetailError(null);

    let abortController = new AbortController();
    let retryTimer: number | null = null;
    let heartbeatTimer: number | null = null;
    let lastEventAt = Date.now();

    // 拉一次完整快照：首次进入、断线重连、页面回到前台都靠它补齐缺口
    const fetchDetail = () => {
      api
      .get<ConversationDto>(`conversations/${activeId}`)
      .then((data) => {
        if (!mounted) return;
        setDetail(data);
        updateSummary(toConversationSummaryUpdate(data));
      })
      .catch((err: Error) => {
        if (!mounted) return;
        setDetailError(err.message || t("conversations.errors.load_detail_failed"));
        setDetail(null);
      })
      .finally(() => {
        if (!mounted) return;
        setDetailLoading(false);
      });
    };

    const scheduleReconnect = () => {
      if (!mounted || retryTimer !== null) return;
      retryTimer = window.setTimeout(() => {
        retryTimer = null;
        if (mounted) connect();
      }, 2000);
    };

    const connect = () => {
      // 重连前先补快照，断联期间漏掉的几条就靠这一步同步回来
      fetchDetail();
      abortController = new AbortController();
      lastEventAt = Date.now();
    void sse<ConversationStreamEvent>(
      `conversations/${activeId}/stream`,
      {
        onMessage: ({ event, data }) => {
          lastEventAt = Date.now();
          idleProbes = 0;
          markBridgeAlive();
          // 性能埋点：记录 SSE 事件到达的时刻，markdown.tsx 渲染完成后对比，
          // 用来量「数据到了 → 画面出来」这段延迟。探测完可整体删掉。
          if (typeof performance !== "undefined" && (event === "node_update" || event === "snapshot")) {
            performance.mark("rkhu-sse-received");
          }
          if (!mounted) return;

          if (event === "error" && data.type === "error") {
            toast.error(data.message);
            return;
          }

          if (event === "snapshot" && data.type === "snapshot") {
            useAppStore.getState().setClockOffset(data.serverTime);
            // 服务端确认已经在生成后，乐观标记就可以撤了
            if (data.conversation.isGenerating) {
              optimisticGeneratingRef.current = false;
              setOptimisticGenerating(false);
            }
            // 新的完整快照到了：丢掉还没应用的增量，否则它们会晚一步写回、把
            // isGenerating 又改回 true（表现为完成瞬间统计消失、按钮变灰）
            pendingUpdatesRef.current = [];
            if (flushTimerRef.current !== null) {
              window.clearTimeout(flushTimerRef.current);
              flushTimerRef.current = null;
            }
            setDetail(data.conversation);
            updateSummary(toConversationSummaryUpdate(data.conversation));
            setDetailError(null);
            setDetailLoading(false);
            return;
          }

          if (event !== "node_update" || data.type !== "node_update") return;

          useAppStore.getState().setClockOffset(data.serverTime);
          if (data.isGenerating) {
            optimisticGeneratingRef.current = false;
            setOptimisticGenerating(false);
          }
          enqueueNodeUpdate(data);
          setDetailError(null);
          setDetailLoading(false);
        },
        onOpen: () => {
          lastEventAt = Date.now();
          idleProbes = 0;
          markBridgeAlive();
        },
        onError: (streamError) => {
          if (!mounted) return;
          console.error("Conversation detail SSE error:", streamError);
          // 断了就重连（重连前会先拉快照补缺口）
          scheduleReconnect();
        },
        onClose: () => {
          if (mounted) scheduleReconnect();
        },
      },
      { signal: abortController.signal },
    );
    };

    // 心跳探活：每 10 秒看一次，超过 30 秒没有任何事件记一次失败；
    // 连续 2 次失败（约 40 秒静默）才判定断开并重连 —— 一次抖动不该弹提示。
    let idleProbes = 0;
    heartbeatTimer = window.setInterval(() => {
      if (!mounted) return;
      if (Date.now() - lastEventAt > 30_000) {
        idleProbes += 1;
        if (idleProbes >= 2) {
          markBridgeDown();
          abortController.abort();
          scheduleReconnect();
        }
        return;
      }
      idleProbes = 0;
    }, 10_000);

    // 页面从后台切回来也同步一次（比真断网更常见）
    const onVisibility = () => {
      if (!document.hidden && mounted) {
        lastEventAt = Date.now();
        fetchDetail();
      }
    };
    document.addEventListener("visibilitychange", onVisibility);

    connect();

    return () => {
      mounted = false;
      document.removeEventListener("visibilitychange", onVisibility);
      if (retryTimer !== null) window.clearTimeout(retryTimer);
      if (heartbeatTimer !== null) window.clearInterval(heartbeatTimer);
      abortController.abort();
    };
  }, [activeId, resetDetail, t, updateSummary]);

  // 一轮回复完成时播放提示音。用 ref 记住上一条生成状态：
  // - 初次打开一个已经生成完的对话（本来就是 false）不会误响
  // - 切换对话时 id 变了，也不会触发
  const lastGeneratingRef = React.useRef<{ id: string | null; generating: boolean }>({
    id: null,
    generating: false,
  });
  const detailId = detail?.id ?? null;
  // 乐观标记也算「生成中」：编辑/发送后服务端可能先推一次旧的空闲状态，
  // 不能让它触发完成音效，也不能让省略号闪一下
  const detailGenerating = (detail?.isGenerating ?? false) || optimisticGenerating;
  // 回复完成且标签页在后台：闪烁标题栏（提示音已有，这里补一个视觉提示）
  const titleFlashTimerRef = React.useRef<number | null>(null);
  const titleFlashBaseRef = React.useRef("");
  const stopTitleFlash = React.useCallback(() => {
    if (titleFlashTimerRef.current !== null) {
      window.clearInterval(titleFlashTimerRef.current);
      titleFlashTimerRef.current = null;
    }
    if (titleFlashBaseRef.current) {
      document.title = titleFlashBaseRef.current;
      titleFlashBaseRef.current = "";
    }
  }, []);
  const startTitleFlash = React.useCallback(() => {
    if (typeof document === "undefined" || !document.hidden) return;
    stopTitleFlash();
    titleFlashBaseRef.current = document.title;
    let highlighted = false;
    titleFlashTimerRef.current = window.setInterval(() => {
      highlighted = !highlighted;
      document.title = highlighted
        ? "● 新回复"
        : titleFlashBaseRef.current;
    }, 900);
    const onVisibilityChange = () => {
      if (!document.hidden) {
        stopTitleFlash();
        document.removeEventListener("visibilitychange", onVisibilityChange);
      }
    };
    document.addEventListener("visibilitychange", onVisibilityChange);
  }, [stopTitleFlash]);
  React.useEffect(() => stopTitleFlash, [stopTitleFlash]);

  React.useEffect(() => {
    const previous = lastGeneratingRef.current;
    if (previous.id === detailId && previous.generating && !detailGenerating) {
      playReplyFinishedSound();
      startTitleFlash();
    }
    lastGeneratingRef.current = { id: detailId, generating: detailGenerating };
  }, [detailId, detailGenerating, startTitleFlash]);

  const selectedNodeMessages = React.useMemo<SelectedNodeMessage[]>(() => {
    if (!detail) return [];
    return detail.messages.map((node) => ({
      node,
      message: node.messages[node.selectIndex] ?? node.messages[0],
    }));
  }, [detail]);

  return {
    detail,
    detailLoading,
    detailError,
    selectedNodeMessages,
    resetDetail,
    markGenerating,
    optimisticGenerating,
  };
}

function useDraftInputController({
  activeId,
  isHomeRoute,
  homeDraftId,
  setHomeDraftId,
  folderId,
  navigate,
  refreshList,
}: {
  activeId: string | null;
  isHomeRoute: boolean;
  homeDraftId: string;
  folderId: string | null;
  setHomeDraftId: React.Dispatch<React.SetStateAction<string>>;
  navigate: ReturnType<typeof useNavigate>;
  refreshList: () => void;
}) {
  const draftKey = activeId ?? (isHomeRoute ? homeDraftId : null);
  const draft = useChatInputStore(
    React.useCallback((state) => (draftKey ? state.drafts[draftKey] : undefined), [draftKey]),
  );

  const setDraftText = useChatInputStore((state) => state.setText);
  const addDraftParts = useChatInputStore((state) => state.addParts);
  const removeDraftPart = useChatInputStore((state) => state.removePartAt);
  const getSubmitParts = useChatInputStore((state) => state.getSubmitParts);
  const clearDraft = useChatInputStore((state) => state.clearDraft);

  const inputText = draft?.text ?? "";
  const inputAttachments = draft?.parts ?? EMPTY_INPUT_ATTACHMENTS;

  const handleInputTextChange = React.useCallback(
    (text: string) => {
      if (!draftKey) return;
      setDraftText(draftKey, text);
    },
    [draftKey, setDraftText],
  );

  const handleAddInputParts = React.useCallback(
    (parts: UIMessagePart[]) => {
      if (!draftKey || parts.length === 0) return;
      addDraftParts(draftKey, parts);
    },
    [addDraftParts, draftKey],
  );

  const handleRemoveInputPart = React.useCallback(
    (index: number) => {
      if (!draftKey) return;
      removeDraftPart(draftKey, index);
    },
    [draftKey, removeDraftPart],
  );

  const handleSubmit = React.useCallback(async () => {
    if (!draftKey) return;

    const parts = getSubmitParts(draftKey);
    if (parts.length === 0) return;

    // 引用跟着这次发送走，发完立即清空，避免下一条还挂着同一个引用
    const quoteTarget = getQuoteTarget();
    const replyTo = quoteTarget ? buildReplyRef(quoteTarget) : undefined;
    setQuoteTarget(null);

    if (activeId) {
      await api.post<{ status: string }>(`conversations/${activeId}/messages`, {
        parts,
        replyTo,
      });
      clearDraft(draftKey);
      return;
    }

    const conversationId = uuidv4();
    setHomeDraftId(createHomeDraftId());

    await api.post<{ status: string }>(`conversations/${conversationId}/messages`, {
      parts,
      folderId,
      replyTo,
    });
    clearDraft(draftKey);

    navigate(`/c/${conversationId}`);
    refreshList();
  }, [
    activeId,
    clearDraft,
    draftKey,
    folderId,
    getSubmitParts,
    navigate,
    refreshList,
    setHomeDraftId,
  ]);

  const replaceDraft = React.useCallback(
    (text: string, parts: UIMessagePart[]) => {
      if (!draftKey) return;
      clearDraft(draftKey);
      setDraftText(draftKey, text);
      addDraftParts(draftKey, parts);
    },
    [addDraftParts, clearDraft, draftKey, setDraftText],
  );

  const clearCurrentDraft = React.useCallback(() => {
    if (!draftKey) return;
    clearDraft(draftKey);
  }, [clearDraft, draftKey]);

  const getCurrentSubmitParts = React.useCallback(() => {
    if (!draftKey) return [];
    return getSubmitParts(draftKey);
  }, [draftKey, getSubmitParts]);

  return {
    draftKey,
    inputText,
    inputAttachments,
    handleInputTextChange,
    handleAddInputParts,
    handleRemoveInputPart,
    handleSubmit,
    replaceDraft,
    clearCurrentDraft,
    getCurrentSubmitParts,
  };
}

const ConversationTimeline = React.memo(
  ({
    activeId,
    isHomeRoute,
    detailLoading,
    detailError,
    selectedNodeMessages,
    isGenerating,
    settings,
    conversationAssistantId,
    contentClassName,
    onEdit,
    onDelete,
    onFork,
    onRegenerate,
    onSelectBranch,
    onToolApproval,
  }: {
    activeId: string | null;
    isHomeRoute: boolean;
    detailLoading: boolean;
    detailError: string | null;
    selectedNodeMessages: SelectedNodeMessage[];
    isGenerating: boolean;
    settings: Settings | null;
    conversationAssistantId: string | null;
    contentClassName?: string;
    onEdit: (message: MessageDto) => void | Promise<void>;
    onDelete: (messageId: string) => Promise<void>;
    onFork: (messageId: string) => Promise<void>;
    onRegenerate: (messageId: string) => Promise<void>;
    onSelectBranch: (nodeId: string, selectIndex: number) => Promise<void>;
    onToolApproval: (
      toolCallId: string,
      approved: boolean,
      reason: string,
      answer?: string,
    ) => Promise<void>;
  }) => {
    const { t } = useTranslation("page");
    // 首字之前：可能在排队，也可能在 prefill，客户端分不出精确阶段，
    // 但界面必须显示「已发出、正在等模型」，不能只转一个圈。
    // 判断依据是本轮（最后一条用户消息之后）有没有助手内容——刚发出时最后一条
    // 就是用户消息，它自己当然有文本，不能拿它当「已经出字」。
    const hasPartContent = (parts: MessageDto["parts"] | undefined) =>
      parts?.some((part) => {
        if (part.type === "text") return part.text.trim().length > 0;
        if (part.type === "reasoning") return part.reasoning.trim().length > 0;
        return part.type === "tool";
      }) ?? false;
    const lastUserIndex = selectedNodeMessages
      .map(({ message }) => message.role)
      .lastIndexOf("USER");
    const thisRoundMessages =
      lastUserIndex >= 0 ? selectedNodeMessages.slice(lastUserIndex + 1) : selectedNodeMessages;
    const hasAssistantContent = thisRoundMessages.some(
      ({ message }) => message.role === "ASSISTANT" && hasPartContent(message.parts),
    );
    const awaitingFirstChunk = isGenerating && !hasAssistantContent;
    const canQuickJump =
      Boolean(activeId) && !detailLoading && !detailError && selectedNodeMessages.length > 1;

    // ── 消息窗口化 ──
    // 长会话动辄三四百条消息、近千个 Markdown 节点，全塞进 DOM 后每次流式更新
    // 主线程都要遍历一遍（实测生成期间几乎排满，网页端比移动端晚十几秒）。
    // 这里只渲染末尾一段，向上滚动再逐步补更早的消息。
    const INITIAL_WINDOW = 40;
    const LOAD_STEP = 40;
    const scrollContext = React.useContext(ConversationScrollContext);
    // null 表示「自动贴末尾窗口」：首次加载时消息还没到，拿不到长度，
    // 用 null 兜底可以避免先渲染全量再收缩（那一帧就是卡顿的来源之一）
    const [visibleStart, setVisibleStart] = React.useState<number | null>(null);
    const sentinelRef = React.useRef<HTMLDivElement | null>(null);
    const windowStart =
      visibleStart ?? Math.max(0, selectedNodeMessages.length - INITIAL_WINDOW);

    // 切换会话时回到末尾窗口；追加新消息时 windowStart 不变（slice 会自动包含新消息）
    React.useEffect(() => {
      setVisibleStart(null);
    }, [activeId]);

    // 手动加载更早消息：IntersectionObserver 在快速滚动/短列表时经常不触发，
    // 给一个显式入口；useTransition 让这 40 条的渲染不阻塞输入，
    // isPending 期间按钮上转圈，用户能看到反馈。
    const [isLoadingEarlier, startLoadingEarlier] = React.useTransition();
    const loadEarlier = React.useCallback(() => {
      const scroller = scrollContext?.ref.current;
      const beforeHeight = scroller?.scrollHeight ?? 0;
      const beforeTop = scroller?.scrollTop ?? 0;
      startLoadingEarlier(() => {
        setVisibleStart(Math.max(0, windowStart - LOAD_STEP));
      });
      // 渲染完再补偿滚动，否则视图会往上跳
      if (scroller) {
        requestAnimationFrame(() => {
          scroller.scrollTop = beforeTop + (scroller.scrollHeight - beforeHeight);
        });
      }
    }, [windowStart, scrollContext]);

    // 顶部哨兵进入视野就补一段更早的消息，并补偿滚动位置避免视图跳动
    React.useEffect(() => {
      const sentinel = sentinelRef.current;
      const scroller = scrollContext?.ref.current;
      if (!sentinel || !scroller || windowStart === 0) return;

      const observer = new IntersectionObserver(
        (entries) => {
          if (!entries[0]?.isIntersecting) return;
          const beforeHeight = scroller.scrollHeight;
          const beforeTop = scroller.scrollTop;
          setVisibleStart(Math.max(0, windowStart - LOAD_STEP));
          requestAnimationFrame(() => {
            scroller.scrollTop = beforeTop + (scroller.scrollHeight - beforeHeight);
          });
        },
        { root: scroller, rootMargin: "300px 0px" },
      );
      observer.observe(sentinel);
      return () => observer.disconnect();
    }, [windowStart, scrollContext]);
    const assistant = React.useMemo(() => {
      if (!settings || !conversationAssistantId) return null;
      return settings.assistants.find((item) => item.id === conversationAssistantId) ?? null;
    }, [conversationAssistantId, settings]);
    // 助手上绑定的工作区：本轮改过的文件卡片要靠它拼 /api/workspaces/{id}/file
    const assistantWorkspaceId = React.useMemo(() => {
      const raw = (assistant as { workspaceId?: unknown } | null)?.workspaceId;
      return typeof raw === "string" && raw.length > 0 ? raw : null;
    }, [assistant]);
    const modelById = React.useMemo(() => {
      const map = new Map<string, ProviderModel>();
      if (!settings) return map;

      for (const provider of settings.providers) {
        for (const model of provider.models) {
          if (!map.has(model.id)) {
            map.set(model.id, model);
          }
        }
      }

      return map;
    }, [settings]);
    // 会话累计成本：从第一条消息加到每个节点，行内只显示单轮，详情显示累计总额
    const cumulativeCostById = React.useMemo(() => {
      const map = new Map<string, number>();
      if (!isCostConfigured(settings?.costSetting)) return map;
      let running = 0;
      for (const { message } of selectedNodeMessages) {
        if (message.usage) {
          running += estimatedCost(message.usage, settings?.costSetting);
        }
        map.set(message.id, running);
      }
      return map;
    }, [selectedNodeMessages, settings?.costSetting]);

    return (
      <>
      {/* 桥通断提示：只在翻转时弹出，不占布局 */}
      <BridgeStatusBanner />
      <Conversation
        className="flex-1 min-h-0"
        conversationId={activeId ?? undefined}
        generating={isGenerating}
        messageCount={selectedNodeMessages.length}
      >
        <ConversationContent
          className={cn("mx-auto w-full max-w-3xl gap-4 px-4 py-6", contentClassName)}
        >
          {!activeId && !isHomeRoute && (
            <ConversationEmptyState
              icon={<MessageSquare className="size-10" />}
              title={t("conversations.empty_state.select_title")}
              description={t("conversations.empty_state.select_description")}
            />
          )}
          {activeId && detailLoading && (
            <ConversationEmptyState
              title={t("conversations.empty_state.loading_title")}
              description={t("conversations.empty_state.loading_description")}
            />
          )}
          {activeId && detailError && (
            <ConversationEmptyState
              title={t("conversations.empty_state.error_title")}
              description={detailError}
            />
          )}
          {!detailLoading && !detailError && activeId && selectedNodeMessages.length === 0 && (
            <ConversationEmptyState
              icon={<MessageSquare className="size-10" />}
              title={t("conversations.empty_state.no_message_title")}
              description={t("conversations.empty_state.no_message_description")}
            />
          )}
          {!detailLoading && !detailError && activeId && windowStart > 0 && (
            // 哨兵 + 手动按钮：滚到顶部仍会自动补，但不灵敏时可以直接点
            <div ref={sentinelRef} className="flex justify-center py-3">
              <button
                type="button"
                onClick={loadEarlier}
                disabled={isLoadingEarlier}
                className="inline-flex items-center gap-2 rounded-full border border-border/60 bg-muted/40 px-3 py-1.5 text-xs text-muted-foreground transition-colors hover:bg-muted hover:text-foreground disabled:opacity-60"
              >
                {isLoadingEarlier ? (
                  <Loader2 className="size-3.5 animate-spin" />
                ) : (
                  <ChevronUp className="size-3.5" />
                )}
                {isLoadingEarlier
                  ? "正在加载更早的消息…"
                  : `加载更早的 ${Math.min(LOAD_STEP, windowStart)} 条消息`}
              </button>
            </div>
          )}
          {!detailLoading &&
            !detailError &&
            activeId &&
            selectedNodeMessages.slice(windowStart).map(({ node, message }, offset) => {
              // index 用完整列表的下标：isLastMessage 等判断不能按窗口内的偏移算
              const index = windowStart + offset;
              const model = message.modelId ? (modelById.get(message.modelId) ?? null) : null;

              return (
                <div
                  key={message.id}
                  id={getConversationMessageAnchorId(message.id)}
                  className="scroll-mt-24"
                >
                  {/* 单条消息的边界：这条渲染炸了只降级这一条，不把整页打进错误页 */}
                  <MessageErrorBoundary messageId={message.id}>
                  <ChatMessage
                    node={node}
                    message={message}
                    loading={isGenerating && index === selectedNodeMessages.length - 1}
                    isLastMessage={index === selectedNodeMessages.length - 1}
                    assistant={assistant}
                    model={model}
                    onEdit={onEdit}
                    onDelete={onDelete}
                    onFork={onFork}
                    onRegenerate={onRegenerate}
                    onQuote={setQuoteTarget}
                    onSelectBranch={onSelectBranch}
                    onToolApproval={onToolApproval}
                    conversationCost={cumulativeCostById.get(message.id) ?? null}
                    workspaceId={assistantWorkspaceId}
                  />
                  </MessageErrorBoundary>
                </div>
              );
            })}

        </ConversationContent>

        {canQuickJump ? (
          <ConversationQuickJump
            items={selectedNodeMessages.map(({ message }) => ({
              id: message.id,
              role: message.role,
              preview: getQuickJumpPreview(message, t),
            }))}
            onBeforeJump={(messageId) => {
              // 目标落在渲染窗口外时先把窗口扩过去，否则锚点还不存在、滚不过去
              const targetIndex = selectedNodeMessages.findIndex((item) => item.message.id === messageId);
              if (targetIndex >= 0 && targetIndex < windowStart) {
                setVisibleStart(Math.max(0, targetIndex - 5));
              }
            }}
          />
        ) : null}
        <ConversationScrollButton />

      </Conversation>
      </>
    );
  },
);

export function meta() {
  return [
    { title: i18n.t("page:conversations.meta.title") },
    {
      name: "description",
      content: i18n.t("page:conversations.meta.description"),
    },
  ];
}

export default function ConversationsPage() {
  const workbench = useWorkbenchController();

  return (
    <WorkbenchProvider value={workbench}>
      <ConversationsPageInner />
    </WorkbenchProvider>
  );
}

function ConversationsPageInner() {
  const { t } = useTranslation("page");
  const navigate = useNavigate();
  const { id: routeId } = useParams();
  const isHomeRoute = !routeId;
  const isMobile = useIsMobile();
  const { panel, closePanel } = useWorkbench();

  const { settings, assistants, currentAssistantId, currentAssistant } = useCurrentAssistant();
  const {
    folders,
    selectedFolderId,
    setSelectedFolderId,
    createFolder,
    renameFolder,
    deleteFolder,
    moveConversationToFolder,
  } = useFolders(currentAssistantId);
  const {
    conversations,
    activeId,
    setActiveId,
    loading,
    error,
    hasMore,
    loadMore,
    refreshList,
    updateConversationSummary,
  } = useConversationList({
    currentAssistantId,
    routeId,
    autoSelectFirst: !isHomeRoute,
    folderId: selectedFolderId,
  });

  const [homeDraftId, setHomeDraftId] = React.useState(() => createHomeDraftId());
  const [editingSession, setEditingSession] = React.useState<EditingSession | null>(null);

  const {
    detail,
    detailLoading,
    detailError,
    selectedNodeMessages,
    resetDetail,
    markGenerating,
    optimisticGenerating,
  } = useConversationDetail(activeId, updateConversationSummary);
  const { currentModel, currentProvider } = useCurrentModel(detail);

  const {
    draftKey,
    inputText,
    inputAttachments,
    handleInputTextChange,
    handleAddInputParts,
    handleRemoveInputPart,
    handleSubmit,
    replaceDraft,
    clearCurrentDraft,
    getCurrentSubmitParts,
  } = useDraftInputController({
    activeId,
    isHomeRoute,
    homeDraftId,
    setHomeDraftId,
    folderId: selectedFolderId,
    navigate,
    refreshList,
  });

  const activeConversation = conversations.find((item) => item.id === activeId);
  const chatSuggestions = detail?.chatSuggestions ?? EMPTY_SUGGESTIONS;

  React.useEffect(() => {
    const base = t("conversations.meta.title");
    document.title = activeConversation?.title ? `${activeConversation.title} - ${base}` : base;
    return () => {
      document.title = base;
    };
  }, [activeConversation?.title, t]);
  const isNewChat = isHomeRoute && !activeId;
  const showSuggestions =
    Boolean(activeId) &&
    !detailLoading &&
    !detailError &&
    chatSuggestions.length > 0 &&
    // 与手机端一致：聊天建议关闭时不显示（含历史遗留的旧建议）
    settings?.enableSuggestion !== false;
  const displaySuggestions = showSuggestions ? chatSuggestions : EMPTY_SUGGESTIONS;

  const handleSelect = React.useCallback(
    (id: string) => {
      setActiveId(id);
      if (routeId !== id) {
        navigate(`/c/${id}`);
      }
    },
    [navigate, routeId, setActiveId],
  );

  React.useEffect(() => {
    setEditingSession(null);
  }, [activeId]);

  const handleAssistantChange = React.useCallback(
    async (assistantId: string) => {
      await api.post<{ status: string }>("settings/assistant", { assistantId });
      setActiveId(null);
      resetDetail();
      if (routeId) {
        navigate("/", { replace: true });
      }
      refreshList();
    },
    [navigate, refreshList, resetDetail, routeId, setActiveId],
  );

  const handleToolApproval = React.useCallback(
    async (toolCallId: string, approved: boolean, reason: string, answer?: string) => {
      if (!activeId) return;
      await api.post<{ status: string }>(`conversations/${activeId}/tool-approval`, {
        toolCallId,
        approved,
        reason,
        ...(answer != null ? { answer } : {}),
      });
    },
    [activeId],
  );

  const handleRegenerate = React.useCallback(
    async (messageId: string) => {
      if (!activeId) return;
      await api.post<{ status: string }>(`conversations/${activeId}/regenerate`, {
        messageId,
      });
    },
    [activeId],
  );

  const handleSelectBranch = React.useCallback(
    async (nodeId: string, selectIndex: number) => {
      if (!activeId) return;
      await api.post<{ status: string }>(`conversations/${activeId}/nodes/${nodeId}/select`, {
        selectIndex,
      });
    },
    [activeId],
  );

  const handleDeleteMessage = React.useCallback(
    async (messageId: string) => {
      if (!activeId) return;
      await api.delete<{ status: string }>(`conversations/${activeId}/messages/${messageId}`);
    },
    [activeId],
  );

  const handleForkMessage = React.useCallback(
    async (messageId: string) => {
      if (!activeId) return;
      const response = await api.post<{ conversationId: string }>(
        `conversations/${activeId}/fork`,
        {
          messageId,
        },
      );
      setActiveId(response.conversationId);
      navigate(`/c/${response.conversationId}`);
      refreshList();
    },
    [activeId, navigate, refreshList, setActiveId],
  );

  const handleStartEdit = React.useCallback(
    async (message: MessageDto) => {
      if (!activeId || (message.role !== "USER" && message.role !== "ASSISTANT")) return;

      // 说错话要马上改：先停掉正在生成的回复，避免编辑完又被旧回复盖掉
      if (detail?.isGenerating) {
        await api
          .post<{ status: string }>(`conversations/${activeId}/stop`)
          .catch(() => undefined);
      }

      const draft = toEditDraft(message);
      if (!draft) return;

      setEditingSession({
        messageId: message.id,
        sourceParts: draft.sourceParts,
        textPartIndex: draft.textPartIndex,
      });
      replaceDraft(draft.text, draft.attachments);
    },
    [activeId, detail?.isGenerating, replaceDraft],
  );

  const handleCancelEdit = React.useCallback(() => {
    setEditingSession(null);
    clearCurrentDraft();
  }, [clearCurrentDraft]);

  const handleClickSuggestion = React.useCallback(
    (suggestion: string) => {
      if (editingSession) {
        setEditingSession(null);
      }
      handleInputTextChange(suggestion);
    },
    [editingSession, handleInputTextChange],
  );

  const handleSend = React.useCallback(async () => {
    // 发送即进入等待态，不等 SSE 首包，避免这段空档里界面毫无反应
    markGenerating();
    if (!editingSession) {
      await handleSubmit();
      return;
    }

    if (!activeId) return;

    const draftParts = getCurrentSubmitParts();
    if (draftParts.length === 0) return;

    const nextParts = buildEditedParts(editingSession, draftParts);

    await api.post<{ status: string }>(
      `conversations/${activeId}/messages/${editingSession.messageId}/edit`,
      { parts: stripEditDraftMetadata(nextParts) },
    );

    setEditingSession(null);
    clearCurrentDraft();
  }, [activeId, clearCurrentDraft, editingSession, getCurrentSubmitParts, handleSubmit, markGenerating]);

  const handleTogglePinConversation = React.useCallback(
    async (conversationId: string) => {
      await api.post<{ status: string }>(`conversations/${conversationId}/pin`);
      refreshList();
    },
    [refreshList],
  );

  const handleRegenerateConversationTitle = React.useCallback(
    async (conversationId: string) => {
      await api.post<{ status: string }>(`conversations/${conversationId}/regenerate-title`);
      refreshList();
    },
    [refreshList],
  );

  const handleMoveConversation = React.useCallback(
    async (conversationId: string, assistantId: string) => {
      await api.post<{ status: string }>(`conversations/${conversationId}/move`, { assistantId });
      if (conversationId === activeId) {
        setActiveId(null);
        resetDetail();
        setHomeDraftId(createHomeDraftId());
        if (routeId === conversationId) {
          navigate("/", { replace: true });
        }
      }
      refreshList();
    },
    [activeId, navigate, refreshList, resetDetail, routeId, setActiveId],
  );

  const handleUpdateConversationTitle = React.useCallback(
    async (conversationId: string, title: string) => {
      await api.post<{ status: string }>(`conversations/${conversationId}/title`, { title });
      refreshList();
    },
    [refreshList],
  );

  const handleDeleteConversation = React.useCallback(
    async (conversationId: string) => {
      await api.delete<Record<string, never>>(`conversations/${conversationId}`, {
        parseJson: (raw) => (raw ? JSON.parse(raw) : {}),
      });
      if (conversationId === activeId) {
        setActiveId(null);
        resetDetail();
        setHomeDraftId(createHomeDraftId());
        if (routeId === conversationId) {
          navigate("/", { replace: true });
        }
      }
      refreshList();
    },
    [activeId, navigate, refreshList, resetDetail, routeId, setActiveId],
  );

  const handleSelectFolder = React.useCallback(
    (folderId: string | null) => {
      setSelectedFolderId(folderId);
    },
    [setSelectedFolderId],
  );

  const handleCreateFolder = React.useCallback(
    async (name: string) => {
      await createFolder(name);
    },
    [createFolder],
  );

  const handleRenameFolder = React.useCallback(
    async (id: string, name: string) => {
      await renameFolder(id, name);
    },
    [renameFolder],
  );

  const handleDeleteFolder = React.useCallback(
    async (id: string) => {
      await deleteFolder(id);
      refreshList();
    },
    [deleteFolder, refreshList],
  );

  const handleMoveConversationToFolder = React.useCallback(
    async (conversationId: string, folderId: string | null) => {
      await moveConversationToFolder(conversationId, folderId);
      refreshList();
    },
    [moveConversationToFolder, refreshList],
  );

  const handleCreateConversation = React.useCallback(() => {
    closePanel();
    setActiveId(null);
    resetDetail();
    setHomeDraftId(createHomeDraftId());

    if (routeId) {
      navigate("/");
    }
  }, [closePanel, navigate, resetDetail, routeId, setActiveId]);

  const handleStop = React.useCallback(async () => {
    if (!activeId) return;
    await api.post<{ status: string }>(`conversations/${activeId}/stop`);
  }, [activeId]);

  const hasWorkbenchPanel = Boolean(panel);
  const workbenchPanelRef = React.useRef<PanelImperativeHandle | null>(null);

  React.useEffect(() => {
    if (isMobile) return;

    const workbenchPanel = workbenchPanelRef.current;
    if (!workbenchPanel) return;

    if (hasWorkbenchPanel) {
      workbenchPanel.expand();
    } else {
      workbenchPanel.collapse();
    }
  }, [hasWorkbenchPanel, isMobile]);

  const chatContent = (
    <div
      className={cn("flex flex-1 flex-col min-h-0 overflow-hidden", isNewChat && "justify-center")}
    >
      {!isNewChat && (
        <div className="relative flex min-h-0 flex-1">
          <ConversationTimeline
            activeId={activeId}
            isHomeRoute={isHomeRoute}
            detailLoading={detailLoading}
            detailError={detailError}
            selectedNodeMessages={selectedNodeMessages}
            isGenerating={(detail?.isGenerating ?? false) || optimisticGenerating}
            settings={settings}
            conversationAssistantId={detail?.assistantId ?? null}
            onEdit={handleStartEdit}
            onDelete={handleDeleteMessage}
            onFork={handleForkMessage}
            onRegenerate={handleRegenerate}
            onSelectBranch={handleSelectBranch}
            onToolApproval={handleToolApproval}
          />
        </div>
      )}

      <div>
        {isNewChat && (
          <div className="mb-4 text-center">
            <div className="mb-3 flex justify-center">
              <div className="[&>svg]:size-16">
                <Logo className="size-16 text-primary" />
              </div>
            </div>
            <p className="text-lg text-muted-foreground">{t("conversations.welcome_prompt")}</p>
          </div>
        )}
        <QueuedMessagesBar
          conversationId={activeId ?? undefined}
          isGenerating={(detail?.isGenerating ?? false) || optimisticGenerating}
          queued={detail?.queuedMessages}
          steering={detail?.steeringMessages}
        />
        <ChatInput
          value={inputText}
          attachments={inputAttachments}
          conversation={detail}
          ready={draftKey !== null}
          isGenerating={(detail?.isGenerating ?? false) || optimisticGenerating}
          disabled={detailLoading || Boolean(detailError)}
          onValueChange={handleInputTextChange}
          onAddParts={handleAddInputParts}
          suggestions={displaySuggestions}
          onSuggestionClick={handleClickSuggestion}
          isEditing={Boolean(editingSession)}
          onCancelEdit={editingSession ? handleCancelEdit : undefined}
          shouldDeleteFileOnRemove={shouldDeleteAttachmentFileOnRemove}
          onRemovePart={handleRemoveInputPart}
          onSend={handleSend}
          onStop={activeId ? handleStop : undefined}
          onExportConversation={
            detail && detail.messages.length > 0
              ? (includeReasoning: boolean) => {
                  const content = convertConversationToMarkdown(detail, includeReasoning);
                  const filename = `${detail.title || "conversation"}.md`;
                  downloadMarkdown(content, filename);
                }
              : undefined
          }
        />
      </div>
    </div>
  );

  return (
    <SidebarProvider defaultOpen className="h-svh overflow-hidden">
      <ConversationSidebar
        conversations={conversations}
        activeId={activeId}
        loading={loading}
        error={error}
        hasMore={hasMore}
        loadMore={loadMore}
        userName={
          settings?.displaySetting.userNickname?.trim() || t("conversations.user.default_name")
        }
        userAvatar={settings?.displaySetting.userAvatar}
        assistants={assistants}
        assistantTags={settings?.assistantTags ?? []}
        currentAssistantId={currentAssistantId}
        onSelect={handleSelect}
        onAssistantChange={handleAssistantChange}
        onPin={handleTogglePinConversation}
        onRegenerateTitle={handleRegenerateConversationTitle}
        onMoveToAssistant={handleMoveConversation}
        onUpdateTitle={handleUpdateConversationTitle}
        onDelete={handleDeleteConversation}
        onCreateConversation={handleCreateConversation}
        webAuthEnabled={settings?.webServerJwtEnabled === true}
        folders={folders}
        selectedFolderId={selectedFolderId}
        onSelectFolder={handleSelectFolder}
        onCreateFolder={handleCreateFolder}
        onRenameFolder={handleRenameFolder}
        onDeleteFolder={handleDeleteFolder}
        onMoveToFolder={handleMoveConversationToFolder}
      />
      <SidebarInset className="flex min-h-svh flex-col overflow-hidden">
        <div className="flex items-center gap-2 border-b px-4 py-3">
          <SidebarTrigger />
          <div className="min-w-0 flex-1">
            <div className="truncate text-sm text-muted-foreground">
              {activeConversation
                ? activeConversation.title
                : t("conversations.header.select_conversation")}
            </div>
            {currentModel && currentProvider ? (
              <div className="truncate text-xs text-muted-foreground/80">
                {`${getAssistantDisplayName(currentAssistant?.name)} / ${getModelDisplayName(currentModel.displayName, currentModel.modelId)} (${currentProvider.name})`}
              </div>
            ) : null}
          </div>
          <WebuiSettingsButton />
          <BackgroundTasksButton />
        </div>

        {!isMobile ? (
          <ResizablePanelGroup orientation="horizontal" className="min-h-0 flex-1">
            <ResizablePanel
              defaultSize={hasWorkbenchPanel ? 64 : 100}
              minSize={40}
              className="flex min-h-0 flex-col"
            >
              {chatContent}
            </ResizablePanel>
            <ResizableHandle
              withHandle
              className={cn(!hasWorkbenchPanel && "pointer-events-none opacity-0")}
            />
            <ResizablePanel
              defaultSize={hasWorkbenchPanel ? 36 : 0}
              minSize={24}
              collapsible
              collapsedSize={0}
              panelRef={workbenchPanelRef}
              className="flex min-h-0 flex-col"
            >
              {panel ? (
                <WorkbenchHost panel={panel} onClose={closePanel} className="border-l-0" />
              ) : null}
            </ResizablePanel>
          </ResizablePanelGroup>
        ) : (
          chatContent
        )}

        {isMobile && panel ? (
          <Drawer
            open={hasWorkbenchPanel}
            onOpenChange={(open) => {
              if (!open) {
                closePanel();
              }
            }}
            direction="bottom"
          >
            <DrawerContent className="h-[85vh] max-h-[85vh]">
              <WorkbenchHost panel={panel} onClose={closePanel} className="border-l-0" />
            </DrawerContent>
          </Drawer>
        ) : null}
      </SidebarInset>
    </SidebarProvider>
  );
}
