/**
 * 流式中的正文：不做 Markdown 解析，只按行渲染纯文本。
 *
 * 生成时文档一直在增长，每来一次更新就整篇重新解析，主线程被占满，
 * 网页端的回复会被拖后十几秒才显示出来（实测移动端比网页端快 14 秒）。
 * 这里退化成纯文本：解析成本归零，只剩浏览器排版。
 * 最后一行还没写完，用透明度 + 轻微模糊遮住，等换行后再「揭露」成正常文字。
 */
export function StreamingPlainText({ text }: { text: string }) {
  const lines = text.split("\n");
  const lastIndex = lines.length - 1;

  return (
    <div className="markdown streaming-text">
      {lines.map((line, index) => (
        <div
          key={index}
          className={index === lastIndex ? "streaming-text__tail" : undefined}
        >
          {line.length > 0 ? line : "\u00A0"}
        </div>
      ))}
    </div>
  );
}
