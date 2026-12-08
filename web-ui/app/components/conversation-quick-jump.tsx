import * as React from "react";
import { ChevronDown, ChevronUp, ChevronsDown, ChevronsUp, ListOrdered } from "lucide-react";
import { useTranslation } from "react-i18next";

import { ConversationScrollContext } from "~/components/extended/conversation";
import { Popover, PopoverContent, PopoverTrigger } from "~/components/ui/popover";

export function getConversationMessageAnchorId(messageId: string): string {
  return `message-anchor-${messageId}`;
}

export interface ConversationQuickJumpItem {
  id: string;
  role: string;
  preview?: string;
}

interface ConversationQuickJumpProps {
  items: ConversationQuickJumpItem[];
  /** 跳转前回调：消息列表做了窗口化，目标可能在视口外还没渲染 */
  onBeforeJump?: (messageId: string) => void;
}

/**
 * 消息导航条（复刻手机端 MessageJumper）。
 *
 * 四个按钮：回到顶部、上一条消息、下一条消息、回到底部；
 * 常驻显示在右侧，滚动时同步当前消息序号。
 */
export function ConversationQuickJump({ items, onBeforeJump }: ConversationQuickJumpProps) {
  const { t } = useTranslation();
  const scrollContext = React.useContext(ConversationScrollContext);
  const scrollRef = scrollContext?.ref;
  const [activeIndex, setActiveIndex] = React.useState(0);
  const canQuickJump = items.length > 1;

  /** 当前视口顶部对应的消息下标：上一条/下一条和页码都以它为基准 */
  const resolveActiveIndex = React.useCallback(() => {
    const element = scrollRef?.current;
    if (!element || items.length === 0) return 0;
    const topLine = element.getBoundingClientRect().top + 24;
    let index = 0;
    items.forEach((item, itemIndex) => {
      const anchor = document.getElementById(getConversationMessageAnchorId(item.id));
      if (anchor && anchor.getBoundingClientRect().top <= topLine) {
        index = itemIndex;
      }
    });
    return index;
  }, [items, scrollRef]);

  React.useEffect(() => {
    const element = scrollRef?.current;
    if (!element || !canQuickJump) return;

    const handleScroll = () => {
      setActiveIndex(resolveActiveIndex());
    };

    // 挂载时也同步一次，常驻显示时页码立刻正确
    handleScroll();
    element.addEventListener("scroll", handleScroll, { passive: true });
    return () => {
      element.removeEventListener("scroll", handleScroll);
    };
  }, [canQuickJump, resolveActiveIndex, scrollRef]);

  /** 跳到第 index 条消息（越界自动收敛到首尾） */
  const jumpToIndex = React.useCallback(
    (index: number) => {
      const target = items[Math.min(Math.max(index, 0), items.length - 1)];
      if (!target) return;
      // 目标可能在渲染窗口之外：先让调用方展开窗口，等两帧 DOM 更新后再滚动
      onBeforeJump?.(target.id);
      requestAnimationFrame(() => {
        requestAnimationFrame(() => {
          const anchor = document.getElementById(getConversationMessageAnchorId(target.id));
          anchor?.scrollIntoView({ behavior: "smooth", block: "start" });
        });
      });
    },
    [items, onBeforeJump],
  );

  if (!canQuickJump) return null;

  /** 角色标签：用户 / 助手 / 其他 */
  const roleLabel = (role: string) => {
    const normalized = role.toUpperCase();
    if (normalized === "USER") return t("quick_jump.role_user");
    if (normalized === "ASSISTANT") return t("quick_jump.role_assistant");
    return t("quick_jump.role_message");
  };

  const buttonClass =
    "flex size-8 items-center justify-center rounded-full border border-border/60 bg-background/85 text-muted-foreground shadow-sm backdrop-blur transition-colors hover:text-foreground";

  return (
    <div className="pointer-events-none fixed inset-y-0 right-0 z-30 flex items-center pr-1.5">
      <div className="pointer-events-auto flex flex-col items-center gap-1.5">
        <button
          aria-label={t("quick_jump.scroll_top")}
          className={buttonClass}
          onClick={() => {
            scrollRef?.current?.scrollTo({ top: 0, behavior: "smooth" });
          }}
          title={t("quick_jump.scroll_top")}
          type="button"
        >
          <ChevronsUp className="size-4" />
        </button>
        <button
          aria-label={t("quick_jump.previous")}
          className={buttonClass}
          onClick={() => {
            jumpToIndex(activeIndex - 1);
          }}
          title={t("quick_jump.previous")}
          type="button"
        >
          <ChevronUp className="size-4" />
        </button>
        <span className="text-[10px] text-muted-foreground tabular-nums">
          {activeIndex + 1}/{items.length}
        </span>
        <button
          aria-label={t("quick_jump.next")}
          className={buttonClass}
          onClick={() => {
            jumpToIndex(activeIndex + 1);
          }}
          title={t("quick_jump.next")}
          type="button"
        >
          <ChevronDown className="size-4" />
        </button>
        {/* 快速跳转：列出全部消息，标注「第几轮/总轮数」，点一条直接过去 */}
        <Popover>
          <PopoverTrigger asChild>
            <button
              aria-label={t("quick_jump.open_list")}
              className={buttonClass}
              title={t("quick_jump.open_list")}
              type="button"
            >
              <ListOrdered className="size-4" />
            </button>
          </PopoverTrigger>
          <PopoverContent align="end" className="w-80 p-1" side="left">
            <div className="max-h-80 overflow-y-auto">
              {items.map((item, itemIndex) => (
                <button
                  className="flex w-full items-start gap-2 rounded-md px-2 py-1.5 text-left text-xs transition-colors hover:bg-muted"
                  key={item.id}
                  onClick={() => {
                    setActiveIndex(itemIndex);
                    jumpToIndex(itemIndex);
                  }}
                  type="button"
                >
                  <span className="shrink-0 text-muted-foreground tabular-nums">
                    {itemIndex + 1}/{items.length}
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className="font-medium text-foreground">{roleLabel(item.role)}</span>
                    <span className="ml-1 line-clamp-2 text-muted-foreground">
                      {item.preview?.trim() || t("quick_jump.no_preview")}
                    </span>
                  </span>
                </button>
              ))}
            </div>
          </PopoverContent>
        </Popover>
        <button
          aria-label={t("quick_jump.scroll_bottom")}
          className={buttonClass}
          onClick={() => {
            scrollContext?.revealBottom();
          }}
          title={t("quick_jump.scroll_bottom")}
          type="button"
        >
          <ChevronsDown className="size-4" />
        </button>
      </div>
    </div>
  );
}
