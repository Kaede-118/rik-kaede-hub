/**
 * 回复完成提示音。
 *
 * 音频文件放在 `public/Succesfull_Hit.ogg`，构建时会被复制到 web 静态资源根目录，
 * 因此运行时用站点根路径访问即可。
 *
 * 浏览器会拦截「没有用户交互」的自动播放（NotAllowedError）。这里吞掉异常：
 * 用户通常已经点过发送/切换对话，有交互授权就能正常响；被拦截时不打断界面。
 */

const SOUND_URL = "/Succesfull_Hit.ogg";

let audio: HTMLAudioElement | null = null;

/** 惰性创建单个 Audio 元素，避免每次回复都新建对象、重复下载 */
function getAudio(): HTMLAudioElement | null {
  if (typeof window === "undefined") {
    return null;
  }
  if (!audio) {
    audio = new Audio(SOUND_URL);
    audio.preload = "auto";
    audio.volume = 0.8;
  }
  return audio;
}

/** 播放一次「回复完成」提示音；连续触发会从头重放 */
export function playReplyFinishedSound(): void {
  const element = getAudio();
  if (!element) {
    return;
  }
  try {
    element.currentTime = 0;
  } catch {
    // 元数据尚未加载时设置 currentTime 会抛错，忽略即可
  }
  void element.play().catch(() => {
    // 自动播放被浏览器拦截，静默忽略
  });
}
