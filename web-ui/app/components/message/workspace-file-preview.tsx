"use client";

import * as React from "react";
import { useTranslation } from "react-i18next";
import { Download, ExternalLink } from "lucide-react";

import Markdown from "~/components/markdown/markdown";
import { Button } from "~/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "~/components/ui/dialog";
import { appendWebAuthQuery } from "~/services/api";
import type { WorkspaceFileContextValue } from "./workspace-file-context";
import { WorkspaceFileContext } from "./workspace-file-context";

const TEXT_PREVIEW_EXTENSIONS = new Set([
  "md", "markdown", "txt", "json", "log", "yaml", "yml", "csv", "html", "htm",
  "css", "js", "mjs", "ts", "tsx", "jsx", "py", "kt", "java", "xml", "sh",
  "bash", "sql", "diff", "patch", "toml", "ini", "env", "c", "cpp", "h", "rs",
  "go", "rb", "php", "swift", "dart", "scala",
]);

function fileNameOf(path: string): string {
  const index = path.lastIndexOf("/");
  return index >= 0 ? path.slice(index + 1) : path;
}

function fileUrl(workspaceId: string, path: string, download = false): string {
  const params = new URLSearchParams({ path });
  if (download) params.set("download", "1");
  return `/api/workspaces/${encodeURIComponent(workspaceId)}/file?${params.toString()}`;
}

/** 给消息正文提供「文件链接 → 预览/下载弹窗」的能力 */
export function WorkspaceFileProvider({
  workspaceId,
  files,
  children,
}: {
  workspaceId: string | null;
  files: string[];
  children: React.ReactNode;
}) {
  const { t } = useTranslation("message");
  const [selectedPath, setSelectedPath] = React.useState<string | null>(null);
  const [preview, setPreview] = React.useState<{ path: string; content: string } | null>(null);
  const [previewError, setPreviewError] = React.useState<string | null>(null);
  const [previewLoading, setPreviewLoading] = React.useState(false);

  const openFile = React.useCallback((path: string) => {
    setSelectedPath(path);
  }, []);

  const value = React.useMemo<WorkspaceFileContextValue>(
    () => ({ workspaceId, files, openFile }),
    [workspaceId, files, openFile],
  );

  const openPreview = React.useCallback(
    async (path: string) => {
      if (!workspaceId) return;
      const url = fileUrl(workspaceId, path);
      const dot = path.lastIndexOf(".");
      const extension = dot >= 0 ? path.slice(dot + 1).toLowerCase() : "";
      if (!TEXT_PREVIEW_EXTENSIONS.has(extension)) {
        window.open(appendWebAuthQuery(url), "_blank", "noopener,noreferrer");
        return;
      }
      setPreviewLoading(true);
      setPreviewError(null);
      try {
        const response = await fetch(appendWebAuthQuery(url));
        if (!response.ok) {
          throw new Error(t("chat_message.edited_file_read_failed", { status: response.status }));
        }
        setPreview({ path, content: await response.text() });
      } catch (error) {
        setPreviewError(error instanceof Error ? error.message : String(error));
      } finally {
        setPreviewLoading(false);
      }
    },
    [t, workspaceId],
  );

  const download = React.useCallback(
    (path: string) => {
      if (!workspaceId) return;
      const link = document.createElement("a");
      link.href = appendWebAuthQuery(fileUrl(workspaceId, path, true));
      link.download = fileNameOf(path);
      document.body.appendChild(link);
      link.click();
      link.remove();
    },
    [workspaceId],
  );

  return (
    <WorkspaceFileContext.Provider value={value}>
      {children}

      <Dialog open={selectedPath !== null} onOpenChange={(open) => !open && setSelectedPath(null)}>
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle className="truncate">
              {selectedPath ? fileNameOf(selectedPath) : ""}
            </DialogTitle>
            <DialogDescription className="truncate">{selectedPath}</DialogDescription>
          </DialogHeader>
          <div className="flex flex-col gap-2">
            <Button
              variant="outline"
              className="justify-start"
              disabled={previewLoading}
              onClick={() => {
                if (!selectedPath) return;
                const path = selectedPath;
                setSelectedPath(null);
                void openPreview(path);
              }}
            >
              <ExternalLink className="size-4" />
              {t("chat_message.edited_file_preview")}
            </Button>
            <Button
              variant="outline"
              className="justify-start"
              onClick={() => {
                if (!selectedPath) return;
                const path = selectedPath;
                setSelectedPath(null);
                download(path);
              }}
            >
              <Download className="size-4" />
              {t("chat_message.edited_file_download")}
            </Button>
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setSelectedPath(null)}>
              {t("chat_message.edited_file_close")}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={preview !== null} onOpenChange={(open) => !open && setPreview(null)}>
        <DialogContent className="flex max-h-[85vh] flex-col sm:max-w-3xl">
          <DialogHeader>
            <DialogTitle className="truncate">{preview ? fileNameOf(preview.path) : ""}</DialogTitle>
            <DialogDescription className="truncate">{preview?.path}</DialogDescription>
          </DialogHeader>
          <div className="min-h-0 flex-1 overflow-auto rounded-md border p-3 text-sm">
            {preview ? <Markdown content={preview.content} /> : null}
          </div>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setPreview(null)}>
              {t("chat_message.edited_file_close")}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {previewError ? <div className="text-xs text-destructive">{previewError}</div> : null}
    </WorkspaceFileContext.Provider>
  );
}
