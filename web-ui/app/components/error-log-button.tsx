import * as React from "react";
import { Copy, X } from "lucide-react";
import { toast } from "sonner";

import { clearClientLogs, formatClientLogs, readClientLogs } from "~/lib/client-log";

/**
 * 右下角「复制报错」小按钮。
 *
 * 只为「页面崩了但没开控制台」这个场景存在：错误在页面内也有缓冲（localStorage，最多 20 条），
 * 点一下就把最近的报错整段复制到剪贴板，直接发出去排查，不用开 F12、也不怕刷新后丢。
 * 没有报错时完全不渲染，不占地方。
 */
export function ErrorLogButton() {
  const [entries, setEntries] = React.useState(() => readClientLogs());
  const [hidden, setHidden] = React.useState(false);

  // 定时同步一次本地缓冲：错误是异步产生的，组件自己拿不到事件
  React.useEffect(() => {
    const sync = () => setEntries(readClientLogs());
    sync();
    const id = window.setInterval(sync, 2000);
    return () => window.clearInterval(id);
  }, []);

  if (hidden || entries.length === 0) return null;

  const copy = async () => {
    try {
      let text = formatClientLogs(entries);
      // 本地缓冲被清过（比如手动清了 localstorage）时，退回后端保留的那份
      if (!text) {
        const res = await fetch("/api/client-log");
        text = await res.text();
      }
      await navigator.clipboard.writeText(text || "(没有可复制的报错)");
      toast.success(`已复制最近 ${entries.length} 条报错`);
    } catch (error) {
      toast.error("复制失败：" + (error instanceof Error ? error.message : String(error)));
    }
  };

  return (
    <div className="fixed right-3 bottom-3 z-[60] flex items-center gap-1 rounded-full border border-destructive/30 bg-destructive/10 px-2 py-1 text-xs shadow-sm backdrop-blur">
      <button
        type="button"
        onClick={() => {
          void copy();
        }}
        className="text-destructive flex items-center gap-1 rounded-full px-2 py-0.5 hover:bg-destructive/21"
        title="复制最近的页面报错"
      >
        <Copy className="size-3" />
        复制报错({entries.length})
      </button>
      <button
        type="button"
        onClick={() => {
          clearClientLogs();
          setHidden(true);
        }}
        className="text-muted-foreground hover:text-foreground rounded-full p-0.5"
        title="清空报错记录"
      >
        <X className="size-3" />
      </button>
    </div>
  );
}
