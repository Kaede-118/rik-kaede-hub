import type { MessageRole, TokenUsage } from "./core";
import type { UIMessageAnnotation } from "./annotations";
import type { UIMessagePart } from "./parts";

/**
 * 消息上保存的模型名称快照，模型被删除后用它显示来源
 * @see ai/src/main/java/me/rerere/ai/ui/Message.kt - ModelSnapshot
 */
export interface ModelSnapshot {
  modelId: string;
  displayName: string;
}

/**
 * 引用：这条消息回复的是哪一条
 * @see ai/src/main/java/me/rerere/ai/ui/Message.kt - ReplyRef
 */
export interface ReplyRef {
  messageId: string;
  /** 卡片上显示的摘要（写入时截断到 40 字） */
  preview: string;
  /**
   * 被引用消息的角色。后端枚举序列化成大写（"USER" / "ASSISTANT"），
   * 和 MessageDto.role 一样由后端转好，前端按字符串处理。
   */
  role: string;
  /** 被引用消息在历史中的序号，仅作展示与调试用 */
  seq?: number;
}

/**
 * UI Message
 * @see ai/src/main/java/me/rerere/ai/ui/Message.kt - UIMessage
 */
export interface UIMessage {
  id: string;
  role: MessageRole;
  parts: UIMessagePart[];
  annotations: UIMessageAnnotation[];
  createdAt: string;
  finishedAt?: string | null;
  modelId?: string | null;
  modelSnapshot?: ModelSnapshot | null;
  usage?: TokenUsage | null;
  /** 模型实际生成耗时（毫秒），不含首 token 延迟、工具执行和审批等待 */
  generationTimeMs?: number | null;
  /** 最后一次请求自己的 usage；usage 是多步工具调用的累计值 */
  lastUsage?: TokenUsage | null;
  /** 这条消息累计请求了多少次模型 */
  stepCount?: number | null;
  translation?: string | null;
  isContextCheckpoint?: boolean;
  /** 引用了哪条消息；null/undefined 表示普通消息 */
  replyTo?: ReplyRef | null;
}
