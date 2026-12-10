import * as React from "react";
import { Settings2 } from "lucide-react";

import { Button } from "~/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "~/components/ui/dialog";
import { Switch } from "~/components/ui/switch";
import api from "~/services/api";
import { useSettingsStore } from "~/stores";

/** 一行开关：左侧标题 + 说明，右侧开关 */
function ToggleRow({
  title,
  description,
  checked,
  disabled,
  onCheckedChange,
}: {
  title: string;
  description?: string;
  checked: boolean;
  disabled?: boolean;
  onCheckedChange: (checked: boolean) => void;
}) {
  return (
    <div className="flex items-start justify-between gap-4 py-2">
      <div className="min-w-0">
        <div className="text-sm">{title}</div>
        {description ? (
          <div className="text-muted-foreground mt-0.5 text-xs leading-relaxed">{description}</div>
        ) : null}
      </div>
      <Switch checked={checked} disabled={disabled} onCheckedChange={onCheckedChange} />
    </div>
  );
}

/**
 * 会同步到手机端的显示开关。
 *
 * 这些都是手机端「显示设置」里已有的项，WebUI 之前只能被动接受、没法调。
 * 改动走后端 `POST /api/settings/display`，写进 DisplaySetting 并持久化，
 * 手机端下次打开就能看到同样的值。
 */
const DISPLAY_TOGGLES: Array<{
  key: string;
  title: string;
  description: string;
}> = [
  {
    key: "showThinkingContent",
    title: "生成时展开思考",
    description: "开：思考中自动显示一段滚动预览；关：思考全程保持收起。",
  },
  {
    key: "autoCloseThinking",
    title: "思考结束后自动收起",
    description: "关掉的话，生成完毕后思考块会保持展开。",
  },
  {
    key: "showLineNumbers",
    title: "代码块显示行号",
    description: "长代码带行号，复制时不含行号。",
  },
  {
    key: "codeBlockAutoWrap",
    title: "代码块自动换行",
    description: "关掉则超长行横向滚动，保持原始排版。",
  },
  {
    key: "showTokenUsage",
    title: "显示 token 用量",
    description: "在消息下方显示输入/输出 token 与缓存命中。",
  },
];

/** 顶栏设置入口：打开 WebUI 设置面板 */
export function WebuiSettingsButton() {
  const [open, setOpen] = React.useState(false);
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  // 正在提交的字段：避免连点时看不出反馈
  const [pendingKey, setPendingKey] = React.useState<string | null>(null);

  const updateDisplay = React.useCallback(async (key: string, value: boolean) => {
    setPendingKey(key);
    try {
      await api.post<{ status: string }>("settings/display", { [key]: value });
    } catch (error) {
      console.warn("[webui-settings] 更新显示设置失败", error);
    } finally {
      setPendingKey(null);
    }
  }, []);

  return (
    <>
      <Button
        aria-label="WebUI 设置"
        onClick={() => setOpen(true)}
        size="icon"
        title="WebUI 设置"
        type="button"
        variant="ghost"
      >
        <Settings2 className="size-4" />
      </Button>

      {/* 关闭时不创建 Dialog 树：这个按钮在 header 里，会话每来一个 chunk
          页面都会重渲染，常驻一棵 Radix Dialog 是白付的协调成本 */}
      {open ? (
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="max-h-[85vh] overflow-y-auto sm:max-w-md">
          <DialogHeader>
            <DialogTitle>WebUI 设置</DialogTitle>
            <DialogDescription>
              「显示」分组会同步到手机端；「本机实验」只存在这个浏览器里。
            </DialogDescription>
          </DialogHeader>

          <div className="space-y-1">
            <div className="text-muted-foreground pt-1 text-xs font-medium">显示（同步手机端）</div>
            {DISPLAY_TOGGLES.map((item) => (
              <ToggleRow
                key={item.key}
                checked={Boolean(displaySetting?.[item.key])}
                description={item.description}
                disabled={pendingKey === item.key || !displaySetting}
                onCheckedChange={(value) => {
                  void updateDisplay(item.key, value);
                }}
                title={item.title}
              />
            ))}
          </div>

        </DialogContent>
      </Dialog>
      ) : null}
    </>
  );
}
