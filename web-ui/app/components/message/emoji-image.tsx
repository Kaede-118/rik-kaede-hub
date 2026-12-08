import * as React from "react";

import { emojiImageUrl } from "~/lib/emoji";
import { cn } from "~/lib/utils";
import { useSettingsStore } from "~/stores/settings";

import { ImageViewer } from "./image-viewer";

/**
 * 消息正文里的一个表情。
 *
 * 图片由 /api/emoji 按名字返回；加载失败时退回显示占位符文本，
 * 免得表情被删掉后正文凭空少一段。
 */
export function EmojiImage({ name, className }: { name: string; className?: string }) {
  const [failed, setFailed] = React.useState(false);
  // 和图片附件一致：点开全屏查看器
  const [viewerOpen, setViewerOpen] = React.useState(false);
  // 文件变了就换 URL：用 fileName 当版本号，避免浏览器一直用旧图
  const version = useSettingsStore(
    (state) => state.settings?.emojis?.find((entry) => entry.name === name)?.fileName,
  );

  React.useEffect(() => {
    setFailed(false);
  }, [name]);

  if (failed) {
    return (
      <span className={cn("text-xs text-muted-foreground", className)}>{"\[emoji:" + name + "]"}</span>
    );
  }

  return (
    <>
      <img
        src={emojiImageUrl(name, version)}
        alt={name}
        title={name}
        loading="lazy"
        onClick={() => setViewerOpen(true)}
        onError={() => setFailed(true)}
        className={cn(
          "max-h-[40vh] w-auto max-w-[50vw] cursor-zoom-in rounded-xl object-contain",
          className,
        )}
      />
      {viewerOpen ? (
        <ImageViewer
          src={emojiImageUrl(name, version)}
          onClose={() => setViewerOpen(false)}
        />
      ) : null}
    </>
  );
}
