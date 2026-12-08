import * as React from "react";
import { ChevronRight, Clock3, Loader2, Square } from "lucide-react";

import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
} from "~/components/ui/dialog";
import {
  Popover,
  PopoverContent,
  PopoverTrigger,
} from "~/components/ui/popover";
import { cn } from "~/lib/utils";
import api from "~/services/api";

/** 后端 /api/tasks 返回的任务形态 */
interface BackgroundTaskDto {
  id: string;
  type: string;
  title: string;
  payload: string;
  status: string;
  createdAt: number;
  startedAt: number | null;
  finishedAt: number | null;
  exitCode: number | null;
  result: string | null;
  log: string;
  conversationId: string | null;
}

/** 列表里保留的已结束任务数量 */
const FINISHED_HISTORY = 5;

const TYPE_TEXT: Record<string, string> = {
  SHELL: "命令",
  AGENT: "AI 子任务",
};

const STATUS_TEXT: Record<string, string> = {
  RUNNING: "运行中",
  DONE: "已完成",
  FAILED: "失败",
  CANCELLED: "已取消",
};

/** 把起止时间格式化成「3分12秒」，运行中按当前时间算 */
function durationText(start: number | null, end: number | null, now: number): string {
  if (!start) return "-";
  const seconds = Math.max(0, Math.floor(((end ?? now) - start) / 1000));
  if (seconds < 60) return seconds + "秒";
  if (seconds < 3600) return Math.floor(seconds / 60) + "分" + (seconds % 60) + "秒";
  return Math.floor(seconds / 3600) + "时" + Math.floor((seconds % 3600) / 60) + "分";
}

/**
 * 顶栏后台任务入口（与手机端一致）：
 * 有任务在跑时转圈并显示数量，点开是列表，点某一条看终端/生成结果。历史留 5 个。
 */
export function BackgroundTasksButton() {
  const [tasks, setTasks] = React.useState<BackgroundTaskDto[]>([]);
  const [open, setOpen] = React.useState(false);
  const [detail, setDetail] = React.useState<BackgroundTaskDto | null>(null);
  const [now, setNow] = React.useState(() => Date.now());

  // 列表轮询：面板打开时快一点，收起时降低频率
  React.useEffect(() => {
    let cancelled = false;
    const load = async () => {
      try {
        const list = await api.get<BackgroundTaskDto[]>("/tasks?limit=20");
        if (!cancelled) setTasks(list);
      } catch {
        // 未登录或后端未启动时静默失败，不打扰界面
      }
    };
    void load();
    const timer = window.setInterval(load, open ? 1500 : 5000);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [open]);

  // 每秒刷新已运行时长
  React.useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  // 详情里的日志会增长，运行中时持续拉单条
  React.useEffect(() => {
    if (!detail || detail.status !== "RUNNING") return;
    const timer = window.setInterval(async () => {
      try {
        const fresh = await api.get<BackgroundTaskDto>("/tasks/" + detail.id);
        setDetail(fresh);
      } catch {
        // 忽略瞬时失败
      }
    }, 1500);
    return () => window.clearInterval(timer);
  }, [detail]);

  const running = tasks.filter((task) => task.status === "RUNNING");
  const finished = tasks.filter((task) => task.status !== "RUNNING").slice(0, FINISHED_HISTORY);

  const stopTask = async (id: string) => {
    try {
      await api.post("/tasks/" + id + "/cancel", {});
    } catch {
      // 后端未提供取消接口时忽略
    }
  };

  return (
    <>
      <Popover open={open} onOpenChange={setOpen}>
        <PopoverTrigger asChild>
          <button
            className="inline-flex items-center gap-1.5 rounded-full border border-border/60 px-2.5 py-1 text-xs text-muted-foreground transition-colors hover:bg-muted"
            type="button"
          >
            {running.length > 0 ? (
              <Loader2 className="size-3.5 animate-spin text-primary" />
            ) : (
              <Clock3 className="size-3.5" />
            )}
            <span>{running.length > 0 ? running.length + " 个后台任务" : "后台任务"}</span>
          </button>
        </PopoverTrigger>
        <PopoverContent align="end" className="w-[380px] p-2">
          {running.length === 0 && finished.length === 0 ? (
            <div className="px-2 py-3 text-xs text-muted-foreground">
              没有后台任务。可以让 AI 用 bg_start 起一个。
            </div>
          ) : null}
          <div className="space-y-1">
            {running.map((task) => (
              <TaskRow
                key={task.id}
                task={task}
                now={now}
                onOpen={() => setDetail(task)}
                onStop={() => void stopTask(task.id)}
              />
            ))}
          </div>
          {finished.length > 0 ? (
            <div className="mt-2 border-t pt-2">
              <div className="px-2 pb-1 text-[11px] text-muted-foreground">
                已结束 {finished.length}
              </div>
              <div className="space-y-1">
                {finished.map((task) => (
                  <TaskRow
                    key={task.id}
                    task={task}
                    now={now}
                    onOpen={() => setDetail(task)}
                  />
                ))}
              </div>
            </div>
          ) : null}
        </PopoverContent>
      </Popover>

      <Dialog open={detail !== null} onOpenChange={(value) => !value && setDetail(null)}>
        <DialogContent className="max-w-2xl">
          <DialogHeader>
            <DialogTitle className="line-clamp-2 text-base">
              {detail?.title || detail?.payload}
            </DialogTitle>
          </DialogHeader>
          {detail ? (
            <div className="space-y-2">
              <div className="text-xs text-muted-foreground">
                {(TYPE_TEXT[detail.type] ?? detail.type) +
                  " · " +
                  (STATUS_TEXT[detail.status] ?? detail.status) +
                  " · " +
                  durationText(detail.startedAt, detail.finishedAt, now)}
              </div>
              <div className="line-clamp-3 rounded-md bg-muted/40 p-2 font-mono text-[11px] text-muted-foreground">
                {detail.payload}
              </div>
              <pre className="max-h-[360px] overflow-auto rounded-md border bg-muted/20 p-3 font-mono text-xs whitespace-pre-wrap break-all">
                {detail.result || detail.log || "（暂无输出）"}
              </pre>
            </div>
          ) : null}
        </DialogContent>
      </Dialog>
    </>
  );
}

function TaskRow({
  task,
  now,
  onOpen,
  onStop,
}: {
  task: BackgroundTaskDto;
  now: number;
  onOpen: () => void;
  onStop?: () => void;
}) {
  const running = task.status === "RUNNING";
  return (
    <div className="flex items-center gap-2 rounded-lg px-2 py-1.5 hover:bg-muted/60">
      <button className="flex min-w-0 flex-1 items-center gap-2 text-left" onClick={onOpen} type="button">
        {running ? (
          <Loader2 className="size-3.5 shrink-0 animate-spin text-primary" />
        ) : (
          <Clock3 className="size-3.5 shrink-0 text-muted-foreground" />
        )}
        <span className="min-w-0 flex-1">
          <span className="block truncate text-xs text-foreground">{task.title || task.payload}</span>
          <span className="block truncate text-[11px] text-muted-foreground">
            {(TYPE_TEXT[task.type] ?? task.type) +
              " · " +
              (STATUS_TEXT[task.status] ?? task.status) +
              " · " +
              durationText(task.startedAt, task.finishedAt, now)}
          </span>
        </span>
        <ChevronRight className="size-3.5 shrink-0 text-muted-foreground" />
      </button>
      {onStop ? (
        <button
          className={cn("rounded-md p-1 text-muted-foreground hover:bg-muted hover:text-foreground")}
          onClick={onStop}
          title="停止"
          type="button"
        >
          <Square className="size-3" />
        </button>
      ) : null}
    </div>
  );
}
