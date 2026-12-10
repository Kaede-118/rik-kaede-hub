import * as React from "react";

import { reportClientError } from "~/lib/client-log";

interface MessageErrorBoundaryProps {
  messageId: string;
  children: React.ReactNode;
}

interface MessageErrorBoundaryState {
  failed: boolean;
}

/**
 * 单条消息的渲染错误边界。
 *
 * WebUI 一条消息会渲染思考链、工具条（streamdown / shiki 也在其中），任何一处抛错
 * （例如 React #310 这类 hooks 顺序问题）都会顺着 React Router 的边界把整页变成错误页。
 * 这里只兜住这一条消息：出错时降级成一行提示，其余消息照常显示，控制台留完整堆栈便于定位。
 */
export class MessageErrorBoundary extends React.Component<
  MessageErrorBoundaryProps,
  MessageErrorBoundaryState
> {
  state: MessageErrorBoundaryState = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  componentDidCatch(error: unknown, info: React.ErrorInfo) {
    console.error("[chat] 消息渲染失败", this.props.messageId, error, info);
    // 同时上报后端（Logcat + webui-client.log），并进本地缓冲供「复制报错」取用
    reportClientError("message-render", {
      messageId: this.props.messageId,
      error: error instanceof Error ? { name: error.name, message: error.message, stack: error.stack } : error,
      componentStack: info.componentStack,
    });
  }

  render() {
    if (this.state.failed) {
      return (
        <div className="text-muted-foreground px-4 py-2 text-xs">
          这条消息渲染失败，详情见控制台（其余消息不受影响）
        </div>
      );
    }
    return this.props.children;
  }
}
