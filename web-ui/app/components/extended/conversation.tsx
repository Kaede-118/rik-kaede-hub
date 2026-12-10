"use client";

import * as React from "react";
import { createPortal } from "react-dom";
import type { ComponentProps } from "react";

import { Button } from "~/components/ui/button";
import { cn } from "~/lib/utils";
import { ArrowDownIcon, DownloadIcon } from "lucide-react";
import { useCallback } from "react";

/**
 * 滚动容器 ref：不跟随新内容自动滚动，只有用户自己滚回底部或点按钮才回到底部。
 * （原来用 use-stick-to-bottom，生成中每帧都把视野拽回底部，滚上去看历史会被拉回来。）
 */
export const ConversationScrollContext = React.createContext<{
  ref: React.RefObject<HTMLDivElement | null>;
  atBottom: boolean;
  /** 回到底部并恢复跟随 */
  revealBottom: () => void;
} | null>(null);

/**
 * 「用户主动展开/收起内容，这次增高别贴底」的通知通道。
 *
 * 刻意做成模块级回调而不是放进 Context：
 * Context 的 value 里带 atBottom，而流式滚动时它会变，
 * 一变就会把**所有**订阅者（包括全部历史消息的思考块）连带重渲染，
 * 实测在 140 tok/s 下让渲染延迟中位数从 204ms 涨到 338ms。
 */
const holdScrollListeners = new Set<() => void>();

/** 通知当前挂载的会话滚动容器：接下来这次增高不要自动贴底 */
export function holdConversationScroll() {
  for (const listener of holdScrollListeners) listener();
}

export type ConversationProps = ComponentProps<"div"> & {
  /** 当前是否在生成回复：用来决定要不要帮用户往下滚一点 */
  generating?: boolean;
  /** 当前对话 id：切换对话时重置滚动位置 */
  conversationId?: string;
  /** 当前消息条数：发送后条数增加时强制贴底（比高度 observer 更可靠） */
  messageCount?: number;
};

export const Conversation = ({
  className,
  children,
  generating = false,
  conversationId,
  messageCount = 0,
  ...props
}: ConversationProps) => {
  const ref = React.useRef<HTMLDivElement>(null);
  const [atBottom, setAtBottom] = React.useState(true);
  // 本轮回复是否已经「滚到半屏就停」：停过之后就不再自动滚，等用户自己滑
  const autoScrollLockedRef = React.useRef(false);
  const lastContentHeightRef = React.useRef(0);
  // 本轮开始时的内容高度：用来算「这一轮已经长高了多少」
  const roundStartHeightRef = React.useRef(0);

  // 跟随开关：默认跟随；用户自己往上滑就停；点「回到底部」恢复
  const followRef = React.useRef(true);
  // 本轮已经被动滚了多少像素（上限 75% 视口，避免长文被一路拖着走）
  const scrolledThisRoundRef = React.useRef(0);

  // 进入 / 切换会话后、用户自己滚动之前的落底标记。
  // 消息是异步加载的：加载中/空状态的高度会先出现一次，
  // 不能用「第一次拿到高度」判定已经落底，否则真正消息到了就停在顶部。
  const pendingInitialScrollRef = React.useRef(true);

  const handleScroll = React.useCallback(() => {
    const element = ref.current;
    if (!element) return;
    const distance = element.scrollHeight - element.scrollTop - element.clientHeight;
    const nearBottom = distance < 48;
    setAtBottom(nearBottom);
    // 停在底部就恢复跟随。
    // 不在这里用 nearBottom 关闭跟随：流式内容把 scrollHeight 撑高时，
    // 浏览器会保持 scrollTop，看起来像「用户离开底部」，会导致滚一点就停。
    // 真正「用户要看历史」由下面的 wheel / touchmove 手势判断。
    if (nearBottom) {
      followRef.current = true;
      pendingInitialScrollRef.current = false;
    }
  }, []);

  // 用户主动上滑 = 想看历史，停止跟随；程序滚动不会触发这里
  React.useEffect(() => {
    const element = ref.current;
    if (!element) return;
    const stopFollowing = () => {
      followRef.current = false;
      pendingInitialScrollRef.current = false;
    };
    const handleWheel = (event: WheelEvent) => {
      if (event.deltaY < 0) stopFollowing();
    };
    let touchStartY = 0;
    const handleTouchStart = (event: TouchEvent) => {
      touchStartY = event.touches[0]?.clientY ?? 0;
    };
    const handleTouchMove = (event: TouchEvent) => {
      const y = event.touches[0]?.clientY ?? 0;
      // 手指往下拖 = 看更早的内容
      if (y - touchStartY > 8) stopFollowing();
    };
    element.addEventListener("wheel", handleWheel, { passive: true });
    element.addEventListener("touchstart", handleTouchStart, { passive: true });
    element.addEventListener("touchmove", handleTouchMove, { passive: true });
    return () => {
      element.removeEventListener("wheel", handleWheel);
      element.removeEventListener("touchstart", handleTouchStart);
      element.removeEventListener("touchmove", handleTouchMove);
    };
  }, []);

  // 新的一轮开始：重置跟随状态与计数，并立即落到底
  React.useEffect(() => {
    if (!generating) return;
    roundStartHeightRef.current = ref.current?.scrollHeight ?? 0;
    scrolledThisRoundRef.current = 0;
    followRef.current = true;
    pendingInitialScrollRef.current = false;
    // 用户消息是发送后异步渲染的，等一帧再量高度
    const element = ref.current;
    if (element) {
      window.requestAnimationFrame(() => {
        element.scrollTop = element.scrollHeight;
      });
    }
  }, [generating]);

  // 进入 / 切换对话时直接落到底部
  React.useEffect(() => {
    pendingInitialScrollRef.current = true;
    followRef.current = true;
    scrolledThisRoundRef.current = 0;
    lastContentHeightRef.current = 0;
    const element = ref.current;
    if (!element) return;
    const raf = window.requestAnimationFrame(() => {
      element.scrollTop = element.scrollHeight;
    });
    return () => window.cancelAnimationFrame(raf);
  }, [conversationId]);

  // 消息条数增加（发送 / 收到新消息）时强制贴底：
  // 高度 observer 有时拿不到 grew，容易漏掉「发完消息停在半空」
  const lastMessageCountRef = React.useRef(0);
  React.useEffect(() => {
    const previousCount = lastMessageCountRef.current;
    lastMessageCountRef.current = messageCount;
    if (messageCount <= previousCount) return;
    const element = ref.current;
    if (!element) return;
    followRef.current = true;
    pendingInitialScrollRef.current = false;
    window.requestAnimationFrame(() => {
      element.scrollTop = element.scrollHeight;
    });
  }, [messageCount]);

  // 回到底部：恢复跟随并立即落底
  const revealBottom = React.useCallback(() => {
    const element = ref.current;
    if (!element) return;
    followRef.current = true;
    scrolledThisRoundRef.current = 0;
    pendingInitialScrollRef.current = false;
    element.scrollTop = element.scrollHeight;
  }, []);

  // 用户主动展开/收起内容时的「静默窗口」截止时间。
  // 窗口内即使内容变高也不贴底，内容才会朝下铺开而不是把视口拽到底。
  const ignoreGrowUntilRef = React.useRef(0);

  const holdScroll = React.useCallback(() => {
    ignoreGrowUntilRef.current = performance.now() + 320;
    // 同步高度基准：窗口结束后不该把这次展开的高度当成「新增长」再补滚一次
    const element = ref.current;
    if (element) lastContentHeightRef.current = element.scrollHeight;
  }, []);

  // 把 holdScroll 挂进模块级通道：展开/收起组件不需要订阅 Context 就能通知到这里
  React.useEffect(() => {
    holdScrollListeners.add(holdScroll);
    return () => {
      holdScrollListeners.delete(holdScroll);
    };
  }, [holdScroll]);

  // 一轮结束：统计行这时才出现，跟随状态就补滚一下
  React.useEffect(() => {
    if (generating) return;
    if (followRef.current) revealBottom();
  }, [generating, revealBottom]);

  // 内容增长：跟随模式下滚到底，但一轮最多滚 75% 屏
  React.useEffect(() => {
    const element = ref.current;
    if (!element) return;
    const content = element.firstElementChild;
    if (!content) return;

    const observer = new ResizeObserver(() => {
      const height = element.scrollHeight;
      const grew = height - lastContentHeightRef.current;
      lastContentHeightRef.current = height;
      // 用户手动展开/收起引起的增高不贴底（见 holdScroll）
      if (performance.now() < ignoreGrowUntilRef.current) return;
      // 用户还没手动滚过：消息异步加载完成、图片撑开高度时都贴到底部。
      // 不能只看「第一次拿到高度」，否则加载中占位会提前消耗掉落底时机。
      if (pendingInitialScrollRef.current) {
        element.scrollTop = height;
        return;
      }
      // 不再要求「生成中」：最后一张图加载完成会撑高内容，生成已经结束时也要继续贴底
      if (grew <= 0 || !followRef.current) return;
      // 保持在底部就一路跟随（用户上滑时 followRef 已被置 false）
      element.scrollTop = height;
    });
    observer.observe(content);
    return () => observer.disconnect();
  }, [generating]);

  const contextValue = React.useMemo(
    () => ({ ref, atBottom, revealBottom }),
    [atBottom, revealBottom],
  );

  return (
    <ConversationScrollContext.Provider value={contextValue}>
      <div
        className={cn("relative min-h-0 flex-1 overflow-y-auto", className)}
        onScroll={handleScroll}
        ref={ref}
        role="log"
        {...props}
      >
        {children}
      </div>
    </ConversationScrollContext.Provider>
  );
};

export type ConversationContentProps = ComponentProps<"div">;

export const ConversationContent = ({ className, ...props }: ConversationContentProps) => (
  // 消息间距 32px → 12px：向 QQ 那种一屏多条的密度靠拢
  <div className={cn("flex flex-col gap-3 p-3", className)} {...props} />
);

export type ConversationEmptyStateProps = ComponentProps<"div"> & {
  title?: string;
  description?: string;
  icon?: React.ReactNode;
};

export const ConversationEmptyState = ({
  className,
  title = "No messages yet",
  description = "Start a conversation to see messages here",
  icon,
  children,
  ...props
}: ConversationEmptyStateProps) => (
  <div
    className={cn(
      "flex size-full flex-col items-center justify-center gap-3 p-8 text-center",
      className,
    )}
    {...props}
  >
    {children ?? (
      <>
        {icon ?? <div className="text-muted-foreground">{null}</div>}
        <div className="space-y-1">
          <h3 className="font-medium text-sm">{title}</h3>
          {description && <p className="text-muted-foreground text-sm">{description}</p>}
        </div>
      </>
    )}
  </div>
);

export type ConversationScrollButtonProps = ComponentProps<typeof Button>;

export const ConversationScrollButton = ({
  className,
  ...props
}: ConversationScrollButtonProps) => {
  const context = React.useContext(ConversationScrollContext);
  const atBottom = context?.atBottom ?? true;
  const revealBottom = context?.revealBottom;

  const handleScrollToBottom = useCallback(() => {
    revealBottom?.();
  }, [revealBottom]);

  if (atBottom) return null;
  if (typeof document === "undefined") return null;

  // 挂到 body：祖先有 transform 时 fixed 会退化；位置对齐输入框（max-w-3xl 居中）的右边缘
  return createPortal(
    <Button
      className={cn(
        "fixed bottom-[calc(10rem+env(safe-area-inset-bottom))] right-[max(0.75rem,calc(50vw-24rem))] z-20 rounded-full shadow-md dark:bg-background dark:hover:bg-muted",
        className,
      )}
      onClick={handleScrollToBottom}
      size="icon"
      type="button"
      variant="outline"
      {...props}
    >
      <ArrowDownIcon className="size-4" />
    </Button>,
    document.body,
  );
};

export interface ConversationMessage {
  role: "user" | "assistant" | "system" | "data" | "tool";
  content: string;
}

export type ConversationDownloadProps = Omit<ComponentProps<typeof Button>, "onClick"> & {
  messages: ConversationMessage[];
  filename?: string;
  formatMessage?: (message: ConversationMessage, index: number) => string;
};

const defaultFormatMessage = (message: ConversationMessage): string => {
  const roleLabel = message.role.charAt(0).toUpperCase() + message.role.slice(1);
  return `**${roleLabel}:** ${message.content}`;
};

export const messagesToMarkdown = (
  messages: ConversationMessage[],
  formatMessage: (message: ConversationMessage, index: number) => string = defaultFormatMessage,
): string => messages.map((msg, i) => formatMessage(msg, i)).join("\n\n");

export const ConversationDownload = ({
  messages,
  filename = "conversation.md",
  formatMessage = defaultFormatMessage,
  className,
  children,
  ...props
}: ConversationDownloadProps) => {
  const handleDownload = useCallback(() => {
    const markdown = messagesToMarkdown(messages, formatMessage);
    const blob = new Blob([markdown], { type: "text/markdown" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = filename;
    document.body.append(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  }, [messages, filename, formatMessage]);

  return (
    <Button
      className={cn(
        "absolute top-4 right-4 rounded-full dark:bg-background dark:hover:bg-muted",
        className,
      )}
      onClick={handleDownload}
      size="icon"
      type="button"
      variant="outline"
      {...props}
    >
      {children ?? <DownloadIcon className="size-4" />}
    </Button>
  );
};
