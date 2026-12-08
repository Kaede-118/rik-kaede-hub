/**
 * 流式中的正文：不做 Markdown 解析，只渲染纯文本。
 *
 * 生成时文档一直在增长，每来一次更新就整篇重新解析，主线程被占满，
 * 网页端的回复会明显落后于移动端（实测落后 40-50 行、约 5-6 秒）。
 *
 * 这里刻意只输出**两个文本节点**（已完成部分 + 仍在写的那一行），
 * 而不是按行拆成几十个 div —— 后者每帧都要重建整棵行树，行越多越慢。
 * 最后一行还没写完，用透明度 + 轻微模糊遮住，换行后自动揭露。
 */
export function StreamingPlainText({ text }: { text: string }) {
  // 最后一行（可能还没写完）：从最后一个换行后开始
  const lastBreak = text.lastIndexOf("\n");
  const settled = lastBreak >= 0 ? text.slice(0, lastBreak + 1) : "";
  const pending = lastBreak >= 0 ? text.slice(lastBreak + 1) : text;

  return (
    <div className="markdown streaming-text">
      <span className="streaming-text__settled">{settled}</span>
      {pending.length > 0 && <span className="streaming-text__tail">{pending}</span>}
    </div>
  );
}
