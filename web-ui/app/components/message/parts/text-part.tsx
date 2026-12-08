import Markdown from "~/components/markdown/markdown";
import { StreamingPlainText } from "~/components/markdown/streaming-text";

interface TextPartProps {
  text: string;
  isAnimating?: boolean;
  onClickCitation?: (id: string) => void;
}

export function TextPart({ text, isAnimating, onClickCitation }: TextPartProps) {
  if (!text) return null;
  return (
    <div data-part="text">
      {isAnimating ? (
        // 生成中走纯文本：Markdown 解析在流式下是「每帧重解析整篇」的大头，
        // 生成结束再一次性渲染成排版好的内容
        <StreamingPlainText text={text} />
      ) : (
        <Markdown content={text} onClickCitation={onClickCitation} />
      )}
    </div>
  );
}
