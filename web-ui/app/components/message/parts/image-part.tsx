import * as React from "react";
import { ImageOff } from "lucide-react";
import { resolveFileUrl } from "~/lib/files";

import { ImageViewer } from "../image-viewer";

interface ImagePartProps {
  url: string;
}

export function ImagePart({ url }: ImagePartProps) {
  const [error, setError] = React.useState(false);
  const [loaded, setLoaded] = React.useState(false);
  // 单击缩略图打开全屏查看器（窗口等高、可缩放拖动）
  const [viewerOpen, setViewerOpen] = React.useState(false);
  const imageUrl = resolveFileUrl(url);

  if (!url) return null;

  if (error) {
    return (
      <div className="flex items-center gap-2 rounded-md border border-destructive/50 bg-destructive/10 px-3 py-2 text-sm text-destructive">
        <ImageOff className="h-4 w-4" />
        <span>Failed to load image: {resolveFileUrl(url)}</span>
      </div>
    );
  }

  return (
    <div className="relative my-2 max-w-[50vw]">
      {!loaded && (
        <div className="flex h-48 items-center justify-center rounded-md border border-muted bg-muted/30">
          <div className="text-sm text-muted-foreground">Loading image...</div>
        </div>
      )}
      <img
        src={imageUrl}
        alt="Message attachment"
        className={`cursor-zoom-in rounded-md border border-muted object-contain ${loaded ? "block" : "hidden"}`}
        onClick={() => setViewerOpen(true)}
        onLoad={() => setLoaded(true)}
        onError={() => setError(true)}
        style={{ maxHeight: "500px", width: "auto" }}
      />
      {viewerOpen ? <ImageViewer src={imageUrl} onClose={() => setViewerOpen(false)} /> : null}
    </div>
  );
}
