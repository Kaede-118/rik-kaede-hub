import * as React from "react";

/**
 * streamdown 自带 Mermaid 组件的替身。
 *
 * 真正的实现在 streamdown 的 chunk-BO2N2NFS.js 里，流式重渲染时会出现
 * hook 数量不一致（React #310），一旦某个代码块被识别成 mermaid，整页就掉进错误边界。
 * 我们的 Markdown 本来就把 mermaid 围栏降级成普通代码块、需要看图时走工作台预览，
 * 所以这里直接把它换成「原样显示源码」的纯函数组件：
 * 不注册任何 hook、不加载 mermaid，也就没有任何顺序问题。
 */
interface MermaidStubProps {
  /** streamdown 传给组件的图表源码 */
  chart?: string;
  /** 兼容其它命名 */
  code?: string;
  children?: React.ReactNode;
}

export function Mermaid({ chart, code, children }: MermaidStubProps) {
  const source =
    typeof chart === "string" && chart.length > 0
      ? chart
      : typeof code === "string" && code.length > 0
        ? code
        : typeof children === "string"
          ? children
          : "";
  return (
    <pre className="bg-muted/40 overflow-x-auto rounded-md p-3 text-xs whitespace-pre-wrap">
      {source}
    </pre>
  );
}

export default Mermaid;
