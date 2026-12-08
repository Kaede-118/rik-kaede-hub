import * as React from "react";
import { useTranslation } from "react-i18next";
import { Streamdown } from "streamdown";

import { StreamingPlainText } from "./streaming-text";
import { cjk } from "@streamdown/cjk";
import remarkGfm from "remark-gfm";
import remarkMath from "remark-math";
import rehypeKatex from "rehype-katex";
import rehypeRaw from "rehype-raw";
import { cn } from "~/lib/utils";
import { getCodePreviewLanguage } from "~/components/workbench/code-preview-language";
import { useOptionalWorkbench } from "~/components/workbench/workbench-context";
import {
  WorkspaceFileContext,
  resolveWorkspaceHref,
} from "~/components/message/workspace-file-context";
import { useSettingsStore } from "~/stores";
import { CodeBlock } from "./code-block";
import "katex/dist/katex.min.css";
// mhchem 扩展: 支持 \ce{} 等化学公式语法
import "katex/dist/contrib/mhchem.mjs";
import "./markdown.css";
import "streamdown/styles.css";

// Regex patterns for preprocessing
const INLINE_LATEX_REGEX = /\\\((.+?)\\\)/g;
const BLOCK_LATEX_REGEX = /\\\[(.+?)\\\]/gs;
const CODE_BLOCK_REGEX = /```[\s\S]*?```|`[^`\n]*`/g;

// 相同内容只预处理一次：流式时内容每帧都变命中不了，但历史消息被重渲染时能省下整段解析
const preProcessCache = new Map<string, string>();
const PREPROCESS_CACHE_LIMIT = 120;

// Preprocess markdown content
function preProcess(content: string): string {
  const cached = preProcessCache.get(content);
  if (cached !== undefined) return cached;
  const processed = preProcessUncached(content);
  if (preProcessCache.size >= PREPROCESS_CACHE_LIMIT) preProcessCache.clear();
  preProcessCache.set(content, processed);
  return processed;
}

function preProcessUncached(content: string): string {
  // Streamdown 的 Mermaid 组件在流式重渲染时会触发 React #310（hook 数量不一致），
  // 整个页面掉进错误边界。这里把 mermaid 围栏降级成普通代码块，图暂不渲染；
  // 需要看图时仍可走工作台的代码预览。
  content = content.replace(/\`\`\`mermaid\b/g, "\`\`\`text");
  // 波浪号围栏同样是合法 Markdown，漏了它 mermaid 还会漏出来
  content = content.replace(/~~~mermaid\b/g, "~~~text");
  // Find all code block positions
  const codeBlocks: { start: number; end: number }[] = [];
  let match;
  const codeBlockRegex = new RegExp(CODE_BLOCK_REGEX.source, "g");
  while ((match = codeBlockRegex.exec(content)) !== null) {
    codeBlocks.push({ start: match.index, end: match.index + match[0].length });
  }

  // 代码块区间按出现顺序排列，用二分判断命中位置：
  // 原来的 some() 对每个 LaTeX 匹配都要线性扫一遍，长文档 + 流式重渲染时是 O(n*m)
  const isInCodeBlock = (position: number): boolean => {
    let low = 0;
    let high = codeBlocks.length - 1;
    while (low <= high) {
      const mid = (low + high) >> 1;
      const range = codeBlocks[mid];
      if (position < range.start) {
        high = mid - 1;
      } else if (position >= range.end) {
        low = mid + 1;
      } else {
        return true;
      }
    }
    return false;
  };

  // Replace inline formulas \( ... \) to $ ... $, skip code blocks
  let result = content.replace(
    new RegExp(INLINE_LATEX_REGEX.source, "g"),
    (match, group1, offset) => {
      if (isInCodeBlock(offset)) {
        return match;
      }
      return `$${group1}$`;
    },
  );

  // Replace block formulas \[ ... \] to $$ ... $$, skip code blocks
  result = result.replace(new RegExp(BLOCK_LATEX_REGEX.source, "gs"), (match, group1, offset) => {
    if (isInCodeBlock(offset)) {
      return match;
    }
    return `$$${group1}$$`;
  });

  return result;
}

type MarkdownProps = {
  content: string;
  className?: string;
  onClickCitation?: (id: string) => void;
  allowCodePreview?: boolean;
  isAnimating?: boolean;
};

function getNodeText(node: React.ReactNode): string {
  if (node == null || typeof node === "boolean") return "";
  if (typeof node === "string" || typeof node === "number") return String(node);
  if (Array.isArray(node)) return node.map(getNodeText).join("");
  if (React.isValidElement<{ children?: React.ReactNode }>(node)) {
    return getNodeText(node.props.children);
  }
  return "";
}

/** 渲染一段 Markdown（单块）：分块外壳会在流式时把长文按块喂进来 */
function MarkdownContent({
  content,
  className,
  onClickCitation,
  allowCodePreview = true,
  isAnimating = false,
}: MarkdownProps) {
  const { t } = useTranslation("markdown");
  const workbench = useOptionalWorkbench();
  // 消息正文里的工作区文件链接（裸文件名或 /workspace/...）走预览/下载弹窗，
  // 由 ChatMessage 提供上下文；没有上下文时退回浏览器默认行为
  const workspaceFileContext = React.useContext(WorkspaceFileContext);
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  const processedContent = React.useMemo(() => preProcess(content), [content]);
  const handlePreviewCode = React.useCallback(
    (language: string, code: string) => {
      if (!allowCodePreview || !workbench) return;

      const previewLanguage = getCodePreviewLanguage(language);
      if (!previewLanguage) return;

      workbench.openPanel({
        type: "code-preview",
        title: t("markdown.code_preview_title", {
          language: previewLanguage.toUpperCase(),
        }),
        payload: {
          language: previewLanguage,
          code,
        },
      });
    },
    [allowCodePreview, t, workbench],
  );

  return (
    <div className={cn("markdown", className)}>
      <Streamdown
        remarkPlugins={[remarkGfm, remarkMath]}
        rehypePlugins={[[rehypeKatex, { trust: true, strict: false }], rehypeRaw]}
        plugins={{ cjk: cjk }}
        animated={{ animation: "fadeIn", sep: 'word', duration: 150 }}
        isAnimating={isAnimating}
        controls={{code: false, mermaid: false}}
        components={{
          pre: ({ children }) => <>{children}</>,
          code: ({ className, children, ...props }) => {
            const match = /language-([A-Za-z0-9_-]+)/.exec(className || "");
            const code = String(children).replace(/\n$/, "");
            const isBlock = code.includes("\n");

            if (match || isBlock) {
              const language = match?.[1] || "";
              return (
                <CodeBlock
                  language={language}
                  code={code}
                  showLineNumbers={displaySetting?.showLineNumbers ?? false}
                  wrapLines={displaySetting?.codeBlockAutoWrap ?? false}
                  onPreview={
                    allowCodePreview && workbench
                      ? () => {
                          handlePreviewCode(language, code);
                        }
                      : undefined
                  }
                />
              );
            }

            return (
              <code className="inline-code" {...props}>
                {children}
              </code>
            );
          },
          a: ({ href, children, ...props }) => {
            const childText = getNodeText(children).trim();

            // Citation format: [citation,domain](id)
            if (childText.startsWith("citation,")) {
              const domain = childText.substring("citation,".length);
              const id = (href || "").trim();

              if (id.length === 6) {
                return (
                  <span
                    className="citation-badge"
                    onClick={() => onClickCitation?.(id)}
                    title={domain}
                  >
                    {domain}
                  </span>
                );
              }

              if (href) {
                return (
                  <a
                    className="citation-badge"
                    href={href}
                    target="_blank"
                    rel="noopener noreferrer"
                    title={domain}
                    {...props}
                  >
                    {domain}
                  </a>
                );
              }
            }

            // 工作区文件链接（裸文件名或 /workspace/...）走预览/下载弹窗，
            // 不要交给浏览器直接下载或 404；不是文件链接则保持原行为
            const workspaceTarget = resolveWorkspaceHref(href, workspaceFileContext.files);
            if (workspaceTarget) {
              return (
                <a
                  href={href}
                  {...props}
                  onClick={(event) => {
                    event.preventDefault();
                    workspaceFileContext.openFile(workspaceTarget);
                  }}
                >
                  {children}
                </a>
              );
            }

            return (
              <a href={href} target="_blank" rel="noopener noreferrer" {...props}>
                {children}
              </a>
            );
          },
        }}
      >
        {processedContent}
      </Streamdown>
    </div>
  );
}

/**
 * 把 Markdown 按空行切成块，代码围栏内不切。
 *
 * 流式渲染时文档会越来越长，每来一次更新就整篇重新解析，主线程被占满，
 * 回复会被拖后好几秒才显示出来。按块切开后，前面已完成的块内容不再变化，
 * 配合 memo 复用它们，只有正在增长的尾块需要重新解析。
 */
function splitMarkdownBlocks(content: string): string[] {
  const blocks: string[] = [];
  let current: string[] = [];
  let fence: string | null = null;

  const flush = () => {
    if (current.length > 0) {
      blocks.push(current.join("\n"));
      current = [];
    }
  };

  for (const line of content.split("\n")) {
    const trimmed = line.trimStart();
    if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
      const marker = trimmed.slice(0, 3);
      if (fence === null) {
        fence = marker;
      } else if (marker === fence) {
        fence = null;
      }
      current.push(line);
      continue;
    }
    if (fence === null && line.trim() === "") {
      flush();
      continue;
    }
    current.push(line);
  }
  flush();
  return blocks;
}

/** 单块渲染器：只比较块内容，其它 props 的引用变化不触发重渲染 */
const MarkdownBlockView = React.memo(
  function MarkdownBlockView(props: MarkdownProps & { block: string }) {
    const { block, ...rest } = props;
    return <MarkdownContent {...rest} content={block} />;
  },
  (prev, next) => prev.block === next.block && prev.isAnimating === next.isAnimating,
);

/**
 * 分块渲染外壳。
 *
 * 尾块在流式期间是纯文本（零解析）；生成结束后也不立刻转 Markdown ——
 * 那一次整块解析要吃掉一两秒，用户会看到「写完了但画面卡住」。
 * 先让纯文本稳稳显示，等浏览器空闲（或最多 1.2s）再换成排版好的内容。
 */
function BlocksRenderer({
  blocks,
  lastIndex,
  isAnimating,
  renderBlock,
  renderTail,
}: {
  blocks: string[];
  lastIndex: number;
  isAnimating: boolean;
  renderBlock: (block: string, index: number) => React.ReactNode;
  renderTail: (block: string, index: number) => React.ReactNode;
}) {
  const [settled, setSettled] = React.useState(false);

  React.useEffect(() => {
    if (isAnimating) {
      setSettled(false);
      return;
    }
    const schedule = (callback: () => void) => {
      if (typeof window.requestIdleCallback === "function") {
        return window.requestIdleCallback(callback, { timeout: 1200 });
      }
      return window.setTimeout(callback, 300);
    };
    const cancel = (id: number) => {
      if (typeof window.cancelIdleCallback === "function") {
        window.cancelIdleCallback(id);
      } else {
        window.clearTimeout(id);
      }
    };
    const id = schedule(() => setSettled(true));
    return () => cancel(id);
  }, [isAnimating]);

  // 尾块用纯文本是为了避免每次 chunk 都重解析 Markdown；
  // 但块一大，就会露出大片没有排版的纯文本（表格、引用都变成素字），
  // 所以超过这个字数就老老实实走 Markdown —— 宁可多花点解析，也不要视觉断层。
  const TAIL_PLAIN_TEXT_MAX = 240;
  const tailAsPlainText =
    (isAnimating || !settled) && (blocks[lastIndex]?.length ?? 0) <= TAIL_PLAIN_TEXT_MAX;

  return (
    <>
      {blocks.map((block, index) =>
        index === lastIndex && tailAsPlainText
          ? renderTail(block, index)
          : renderBlock(block, index),
      )}
    </>
  );
}

export default function Markdown(props: MarkdownProps) {
  // 流式与完成后都分块：流式时前面的块不重解析，完成后也逐块增量渲染
  const blocks = React.useMemo(() => splitMarkdownBlocks(props.content), [props.content]);

  // 块太少没有收益，反而多一层组件
  if (blocks.length >= 3) {
    const lastIndex = blocks.length - 1;
    return (
      <BlocksRenderer
        key={props.content.length === 0 ? "empty" : "blocks"}
        blocks={blocks}
        lastIndex={lastIndex}
        isAnimating={Boolean(props.isAnimating)}
        renderBlock={(block, index) => (
          <MarkdownBlockView key={index} {...props} block={block} isAnimating={false} />
        )}
        renderTail={(block, index) => <StreamingPlainText key={index} text={block} />}
      />
    );
  }

  return <MarkdownContent {...props} />;
}
