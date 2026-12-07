"use client";

import * as React from "react";

export interface WorkspaceFileContextValue {
  workspaceId: string | null;
  /** 本轮写过的工作区文件（原始沙箱路径），用来把裸文件名还原成完整路径 */
  files: string[];
  openFile: (path: string) => void;
}

export const WorkspaceFileContext = React.createContext<WorkspaceFileContextValue>({
  workspaceId: null,
  files: [],
  openFile: () => {},
});

/**
 * 把 Markdown 里的链接还原成工作区文件路径。
 *
 * 模型常写裸文件名（preview-new.md）或 /workspace/... 路径；前者靠本轮工具
 * 调用记录里的文件名匹配，后者直接用。返回 null 表示不是文件链接，走浏览器默认行为。
 */
export function resolveWorkspaceHref(href: string | undefined, files: string[]): string | null {
  if (!href) return null;
  let path = href.trim();
  if (!path || path.startsWith("#") || /^https?:\/\//i.test(path)) return null;
  if (path.startsWith("file://")) path = path.slice("file://".length);
  try {
    path = decodeURIComponent(path);
  } catch {
    // 编码坏了就按原样用
  }
  if (path.startsWith("/workspace/")) return path;
  const name = path.split("/").pop();
  if (!name) return null;
  return files.find((file) => file.split("/").pop() === name) ?? null;
}
