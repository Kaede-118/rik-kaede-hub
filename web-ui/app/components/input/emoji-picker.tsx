import * as React from "react";
import { Smile } from "lucide-react";
import { useTranslation } from "react-i18next";

import { Button } from "~/components/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "~/components/ui/popover";
import { emojiImageUrl } from "~/lib/emoji";
import { cn } from "~/lib/utils";
import { useSettingsStore } from "~/stores/settings";

interface EmojiPickerButtonProps {
  disabled?: boolean;
  /** 选中一个表情：调用方决定「插入占位符」还是「直接发送」 */
  onPick: (name: string) => void;
}

/**
 * 输入栏的表情入口。
 *
 * 面板从按钮上方弹出（side=top），与手机端一致；图片走 /api/emoji 按名字取。
 */
export function EmojiPickerButton({ disabled, onPick }: EmojiPickerButtonProps) {
  const { t } = useTranslation("input");
  const emojis = useSettingsStore((state) => state.settings?.emojis) ?? [];
  const [open, setOpen] = React.useState(false);
  const sorted = React.useMemo(
    () => [...emojis].sort((a, b) => (a.addedAt ?? 0) - (b.addedAt ?? 0)),
    [emojis],
  );

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button
          aria-label={t("chat.emoji")}
          className="size-8 rounded-full text-muted-foreground hover:text-foreground"
          disabled={disabled}
          size="icon"
          title={t("chat.emoji")}
          type="button"
          variant="ghost"
        >
          <Smile className="size-4" />
        </Button>
      </PopoverTrigger>
      {/* 面板与格子都放大一倍：小表情在桌面上很难点准 */}
      <PopoverContent align="start" className="w-[30rem] p-3" side="top">
        {sorted.length === 0 ? (
          <p className="px-1 py-3 text-xs text-muted-foreground">{t("chat.emoji_empty")}</p>
        ) : (
          <div className="grid max-h-[28rem] grid-cols-4 gap-2 overflow-y-auto">
            {sorted.map((emoji) => (
              <button
                className="flex flex-col items-center gap-1 rounded-lg p-2 hover:bg-accent"
                key={emoji.fileName || emoji.name}
                onClick={() => {
                  onPick(emoji.name);
                  setOpen(false);
                }}
                title={emoji.name}
                type="button"
              >
                <img
                  alt={emoji.name}
                  className={cn("size-24 rounded-md object-contain")}
                  loading="lazy"
                  src={emojiImageUrl(emoji.name, emoji.fileName)}
                />
                <span className="w-full truncate text-[11px] text-muted-foreground">
                  {emoji.name}
                </span>
              </button>
            ))}
          </div>
        )}
      </PopoverContent>
    </Popover>
  );
}
