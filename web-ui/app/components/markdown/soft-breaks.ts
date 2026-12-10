/**
 * 把段落里的软换行（单个 \n）转成硬换行（<br>）。
 *
 * Markdown 规范里，源码中的单个换行只是「软换行」，渲染时会并成一段；
 * 手机端的渲染器却按硬换行处理，于是同一段内容两边看起来不一样：
 * WebUI 挤成一坨，手机端分行显示。
 *
 * 这里让 WebUI 也按硬换行走，和手机端保持一致。
 * 只处理段落内部，代码块、表格单元格不受影响。
 */

type MdNode = {
  type?: string;
  value?: string;
  children?: MdNode[];
};

/** 递归遍历，把段落里含换行的文本节点拆成「文本 + 换行」序列 */
function walk(node: MdNode, insideParagraph: boolean) {
  if (!node.children) return;
  const next: MdNode[] = [];
  for (const child of node.children) {
    if (child.type === "text" && typeof child.value === "string" && child.value.includes("\n")) {
      const paragraphs = node.type === "paragraph";
      if (!paragraphs && !insideParagraph) {
        next.push(child);
        continue;
      }
      const parts = child.value.split("\n");
      parts.forEach((part, index) => {
        if (index > 0) next.push({ type: "break" });
        if (part.length > 0) next.push({ type: "text", value: part });
      });
      continue;
    }
    walk(child, insideParagraph || node.type === "paragraph");
    next.push(child);
  }
  node.children = next;
}

/** remark 插件：让单换行成为硬换行 */
export function remarkSoftBreaks() {
  return (tree: MdNode) => {
    walk(tree, false);
  };
}
