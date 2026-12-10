import * as React from "react";
import { useTranslation } from "react-i18next";
import { Streamdown } from "streamdown";

import { cjk } from "@streamdown/cjk";
import remarkGfm from "remark-gfm";
import { remarkSoftBreaks } from "./soft-breaks";
import { useThrottleMarkdownRender } from "./use-throttle-markdown";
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
  // 大小写不敏感、且把 mmd 一起算上：模型常写成 Mermaid / mmd，
  // 之前只匹配小写 mermaid，漏过去就会渲染 streamdown 自带的 mermaid 组件 → React #310
  content = content.replace(/^(`{3}|~{3})[ \t]*(?:mermaid|mmd)\b/gim, "$1text");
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
  /** 在这块内容的末尾追加闪烁光标（流式时挂在最后一个已渲染块上） */
  trailingCursor?: boolean;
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
  trailingCursor = false,
}: MarkdownProps) {
  const { t } = useTranslation("markdown");
  const workbench = useOptionalWorkbench();
  // 消息正文里的工作区文件链接（裸文件名或 /workspace/...）走预览/下载弹窗，
  // 由 ChatMessage 提供上下文；没有上下文时退回浏览器默认行为
  const workspaceFileContext = React.useContext(WorkspaceFileContext);
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  // 性能埋点：记录「拿到内容 → 预处理完成」的耗时，配合 conversations.tsx 的
  // SSE 接收时间戳，能算出「数据到达 → 实际渲染」这一段的延迟。
  // 用 performance.mark（零业务开销），探测完可整体删掉。
  React.useEffect(() => {
    if (typeof performance === "undefined") return;
    performance.mark("rkhu-markdown-rendered");
    try {
      performance.measure("rkhu-render-lag", "rkhu-sse-received", "rkhu-markdown-rendered");
    } catch {
      // 没有起点 mark 时忽略
    }
  }, [content]);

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
    <div className={cn("markdown", className)} data-trailing-cursor={trailingCursor ? "true" : undefined}>
      <Streamdown
        remarkPlugins={[remarkSoftBreaks, remarkGfm, remarkMath]}
        rehypePlugins={[[rehypeKatex, { trust: true, strict: false }], rehypeRaw]}
        plugins={{ cjk: cjk }}
        // 不再传 animated / isAnimating：streamdown 的打字机动画是 React #310
        // （hook 数量不一致）的主要嫌疑源，而我们已经用「尾块纯文本」实现了逐段呈现，
        // 不需要它再叠一层词级动画。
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
  // `$$` 公式块内部不切：切开后两边都是不完整的公式，KaTeX 直接渲染失败
  let inMath = false;

  const flush = () => {
    if (current.length > 0) {
      blocks.push(current.join("\n"));
      current = [];
    }
  };

  const lines = content.split("\n");
  for (let i = 0; i < lines.length; i += 1) {
    const line = lines[i];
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

    // 围栏外的 `$$`：一行里出现奇数个才翻转公式块状态
    //（`$$a+b$$` 这种行内公式是偶数个，不翻转）
    //
    // 用 includes + indexOf 手工计数，不用 split：split 每行都会分配一个数组，
    // 140 tok/s 下这是每秒上千次的小对象分配，实测能省下可观的 GC 压力。
    if (fence === null && line.includes("$$")) {
      let markers = 0;
      for (let at = line.indexOf("$$"); at !== -1; at = line.indexOf("$$", at + 2)) {
        markers += 1;
      }
      if (markers % 2 === 1) inMath = !inMath;
    }

    if (fence === null && !inMath && line.trim() === "") {
      // 引用块之间的空行不切：`> a` / 空行 / `> b` 是同一段引用，
      // 切开会在中间多出一道缝
      const previousIsQuote =
        current.length > 0 && current[current.length - 1].trimStart().startsWith(">");
      if (previousIsQuote) {
        let next = i + 1;
        while (next < lines.length && lines[next].trim() === "") next += 1;
        if (next < lines.length && lines[next].trimStart().startsWith(">")) {
          current.push(line);
          continue;
        }
      }
      flush();
      continue;
    }

    current.push(line);
  }
  flush();
  return blocks;
}

/** 单块渲染器：只比较块内容，其它 props 的引用变化不触发重渲染 */
/**
 * 单块渲染的兜底边界。
 *
 * streamdown 内部（尤其 mermaid 分支）存在 hook 数量不一致的隐患（React #310），
 * 一旦抛出就会顺着 React Router 的错误边界把整页变成白屏。
 * 这里只兜住这一个块：出错时退回纯文本，其余消息继续正常显示。
 */
class BlockErrorBoundary extends React.Component<
  { children: React.ReactNode; fallback: string },
  { failed: boolean }
> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  componentDidCatch(error: unknown) {
    // 只记录，不往上抛：白屏比「这一块降级」糟糕得多
    console.warn("[markdown] block render failed, fallback to plain text", error);
  }

  render() {
    if (this.state.failed) {
      return <pre className="whitespace-pre-wrap break-words">{this.props.fallback}</pre>;
    }
    return this.props.children;
  }
}

const MarkdownBlockView = React.memo(
  function MarkdownBlockView(props: MarkdownProps & { block: string }) {
    const { block, ...rest } = props;
    return (
      <BlockErrorBoundary fallback={block}>
        <MarkdownContent {...rest} content={block} />
      </BlockErrorBoundary>
    );
  },
  (prev, next) =>
    prev.block === next.block &&
    prev.isAnimating === next.isAnimating &&
    prev.trailingCursor === next.trailingCursor,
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
  renderBlock: (block: string, index: number, trailingCursor: boolean) => React.ReactNode;
  renderTail: (block: string, index: number) => React.ReactNode;
}) {
  const [settled, setSettled] = React.useState(false);
  // 尾块用 Markdown 渲染，但按「上次渲染耗时」节流（见 use-throttle-markdown）。
  // 之前尾块是纯文本，虽然快，但会把 ** 之类的标记裸露出来，观感很糙。
  const streamingTailForThrottle = isAnimating || !settled;
  const throttledTail = useThrottleMarkdownRender(
    blocks[blocks.length - 1] ?? "",
    streamingTailForThrottle,
  );

  React.useEffect(() => {
    if (isAnimating) {
      setSettled(false);
      return;
    }
    // 结束后的尾块转 Markdown。
    //
    // 以前给 1200ms 空闲超时，主线程一忙就会拖到超时上限，实测用户能看到
    // 「生成完了但画面停一秒才排版」。这里压到 250ms：宁可多花那 0.6s 的解析，
    // 也不要让收尾看起来卡住。
    const schedule = (callback: () => void) => {
      if (typeof window.requestIdleCallback === "function") {
        return window.requestIdleCallback(callback, { timeout: 250 });
      }
      return window.setTimeout(callback, 120);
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

  // 尾块（还没写完的那一段）**不渲染**。
  //
  // 之前的两种做法都有各自的毛病：
  //   纯文本 → 表格/引用变成素字，大片文字没有排版；
  //   直接走 Markdown → 每来一个 chunk 就把整块重新解析一遍，长段落直接卡住。
  // 现在只在块**写完**（遇到下一个空行）时才渲染它：既有完整排版，也不重解析。
  // 代价是观感变成「一段一段出现」而不是逐字，用一个小圆点提示还在写。
  const streamingTail = isAnimating || !settled;

  return (
    <>
      {blocks.map((block, index) => {
        // 尾块（正在写的那段）用 Markdown 实时渲染，保证逐字可见；
        // 节流只控制提交频率，定时器到点会读到最新内容，不会像旧实现那样
        // 每个 chunk 都重置定时器、导致输出一直停在最早的一小段。
        if (index === lastIndex && streamingTail) return renderTail(throttledTail, index);
        return renderBlock(block, index, false);
      })}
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
        renderBlock={(block, index, trailingCursor) => (
          <MarkdownBlockView
            key={index}
            {...props}
            block={block}
            isAnimating={false}
            trailingCursor={trailingCursor}
          />
        )}
        renderTail={(block, index) => (
          <MarkdownBlockView
            key={index}
            {...props}
            block={block}
            isAnimating={false}
            trailingCursor
          />
        )}
      />
    );
  }

  return (
    <BlockErrorBoundary fallback={props.content}>
      <MarkdownContent {...props} />
    </BlockErrorBoundary>
  );
}
