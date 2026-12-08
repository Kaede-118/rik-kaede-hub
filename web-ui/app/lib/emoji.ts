/**
 * 表情占位符解析（与手机端 EmojiPlaceholder 同一套语法）。
 *
 * 正文里写作 [emoji:名字]。两条规则：
 * 1. 只有名字确实存在于表情包时才当成表情（未知名字原样保留文本）；
 * 2. 围栏代码块与行内代码里的占位符不处理（模型常在代码里讲解语法）。
 */

/** 代码段或占位符：整段扫描，代码段保持文本（\x60 是反引号） */
const TOKEN_SOURCE = "\x60\x60\x60[\\s\\S]*?\x60\x60\x60|\x60[^\x60\\n]*\x60|\\[emoji:([^[\\]\\n]{1,32})\\]";

export type EmojiSegment =
  | { type: "text"; text: string }
  | { type: "emoji"; name: string };

/** 生成占位符 */
export function emojiPlaceholder(name: string): string {
  return "[emoji:" + name + "]";
}

/**
 * 把正文切成「文本 / 表情」交替的段。
 *
 * @param text  正文
 * @param known 已知表情名集合；为空时不把任何占位符当表情
 */
export function parseEmojiSegments(text: string, known?: Set<string>): EmojiSegment[] {
  if (!text) return [];
  const result: EmojiSegment[] = [];
  const pattern = new RegExp(TOKEN_SOURCE, "g");
  let last = 0;
  let match: RegExpExecArray | null;

  while ((match = pattern.exec(text)) !== null) {
    const rawName = match[1];
    // 代码段没有捕获组：整体跳过，留给文本
    if (rawName === undefined) continue;
    const name = rawName.trim();
    if (!known || !known.has(name)) continue;

    if (match.index > last) {
      result.push({ type: "text", text: text.slice(last, match.index) });
    }
    result.push({ type: "emoji", name });
    last = match.index + match[0].length;
  }

  if (last < text.length) {
    result.push({ type: "text", text: text.slice(last) });
  }
  return result;
}

/** 正文里是否有可渲染的表情占位符 */
export function hasEmojiPlaceholder(text: string, known?: Set<string>): boolean {
  return parseEmojiSegments(text, known).some((segment) => segment.type === "emoji");
}

/** 表情图片地址：走后端 /api/emoji（与 /api/ai-icon 一样不需要 Authorization 头） */
export function emojiImageUrl(name: string, version?: string): string {
  const base = "/api/emoji?name=" + encodeURIComponent(name);
  return version ? base + "&v=" + encodeURIComponent(version) : base;
}
