"use client";

import * as React from "react";
import { useTranslation } from "react-i18next";
import { Download, ExternalLink, FileText } from "lucide-react";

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
import type { MessageDto, ToolPart } from "~/types";

/** 手机端 EditedFilesList 认的同一组工具 */
const WORKSPACE_FILE_TOOLS = new Set(["workspace_write_file", "workspace_edit_file"]);
const MAX_VISIBLE = 3;

/** 能当文本读取、交给 Markdown/代码块渲染的扩展名 */
const TEXT_PREVIEW_EXTENSIONS = new Set([
  "md",
  "markdown",
  "txt",
  "json",
  "log",
  "yaml",
  "yml",
  "csv",
  "html",
  "htm",
  "css",
  "js",
  "mjs",
  "ts",
  "tsx",
  "jsx",
  "py",
  "kt",
  "java",
  "xml",
  "sh",
  "bash",
  "sql",
  "diff",
  "patch",
  "toml",
  "ini",
  "env",
  "c",
  "cpp",
  "h",
  "rs",
  "go",
  "rb",
  "php",
  "swift",
  "dart",
  "scala",
]);

export function extractEditedFiles(message: MessageDto): string[] {
  const seen = new Set<string>();
  const files: string[] = [];
  // 流式 node_update 推送的节点可能缺字段（首次 GET 才完整），这里全部按可选处理，
  // 任何一条异常数据都只跳过它自己，不能让整个消息渲染崩掉（会触发整页 Oops）
  const parts = Array.isArray(message.parts) ? message.parts : [];
  for (const part of parts) {
    try {
      if (!part || part.type !== "tool") continue;
      const tool = part as ToolPart;
      if (!WORKSPACE_FILE_TOOLS.has(tool.toolName)) continue;
      // 还没执行的调用不算「已改」
      if (tool.approvalState?.type === "pending") continue;
      if (typeof tool.input !== "string" || !tool.input.trim()) continue;
      const parsed = JSON.parse(tool.input) as { path?: unknown } | null;
      const path = parsed?.path;
      if (typeof path !== "string" || !path.trim() || seen.has(path)) continue;
      seen.add(path);
      files.push(path);
    } catch {
      // 单条工具数据不完整时跳过，不影响其它文件
    }
  }
  return files;
}

function fileNameOf(path: string): string {
  const index = path.lastIndexOf("/");
  return index >= 0 ? path.slice(index + 1) : path;
}

function fileUrl(workspaceId: string, path: string, download = false): string {
  const params = new URLSearchParams({ path });
  if (download) params.set("download", "1");
  return `/api/workspaces/${encodeURIComponent(workspaceId)}/file?${params.toString()}`;
}

/**
 * 本轮改过的 workspace 文件。
 *
 * 路径是沙箱里的写法（/workspace/x.md 等），Web 服务不能直接拼相对路径读取，
 * 一律经 /api/workspaces/{id}/file 由后端解析到宿主机真实文件。
 */
export function ChatMessageEditedFiles({
  message,
  workspaceId,
}: {
  message: MessageDto;
  workspaceId?: string | null;
}) {
  const { t } = useTranslation("message");
  const files = React.useMemo(() => extractEditedFiles(message), [message.parts]);
  const [expanded, setExpanded] = React.useState(false);
  const [selectedPath, setSelectedPath] = React.useState<string | null>(null);
  const [preview, setPreview] = React.useState<{ path: string; content: string } | null>(null);
  const [previewError, setPreviewError] = React.useState<string | null>(null);
  const [previewLoading, setPreviewLoading] = React.useState(false);

  if (files.length === 0 || !workspaceId) return null;

  const visibleFiles = expanded ? files : files.slice(0, MAX_VISIBLE);
  const hiddenCount = files.length - MAX_VISIBLE;

  const openPreview = React.useCallback(
    async (path: string) => {
      if (!workspaceId) return;
      const url = fileUrl(workspaceId, path);
      const dot = path.lastIndexOf(".");
      const extension = dot >= 0 ? path.slice(dot + 1).toLowerCase() : "";
      // 图片/PDF/音视频这类交给浏览器自己预览；文本才拉回来渲染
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
    <div className="flex flex-wrap items-center gap-1.5" data-message-edited-files>
      {visibleFiles.map((path) => (
        <button
          key={path}
          type="button"
          onClick={() => setSelectedPath(path)}
          className="flex max-w-[220px] items-center gap-1.5 rounded-full bg-muted/70 px-2.5 py-1 text-xs text-foreground/80 transition-colors hover:bg-muted"
          title={path}
        >
          <FileText className="size-3.5 shrink-0" />
          <span className="truncate">{fileNameOf(path)}</span>
        </button>
      ))}
      {hiddenCount > 0 && !expanded ? (
        <button
          type="button"
          onClick={() => setExpanded(true)}
          className="rounded-full bg-muted/70 px-2.5 py-1 text-xs text-muted-foreground"
        >
          +{hiddenCount}
        </button>
      ) : null}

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

      {previewError ? (
        <div className="w-full text-xs text-destructive">{previewError}</div>
      ) : null}
    </div>
  );
}
