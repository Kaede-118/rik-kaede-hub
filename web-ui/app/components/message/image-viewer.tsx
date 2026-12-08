import * as React from "react";
import { createPortal } from "react-dom";
import { X } from "lucide-react";

interface ImageViewerProps {
  /** 已解析好的图片地址 */
  src: string;
  onClose: () => void;
}

/** 相对「窗口等高」基准的最大放大倍率 */
const MAX_SCALE_FACTOR = 5;
/** 双击放大倍率 */
const DOUBLE_TAP_FACTOR = 2;
/** 双击判定的时间窗（毫秒） */
const DOUBLE_TAP_WINDOW = 300;
/** 默认显示高度占视口的比例：60% 更接近 SNS 观感，四周留黑边 */
const DEFAULT_VIEWPORT_HEIGHT_RATIO = 0.6;

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}

/**
 * 全屏图片查看器（SNS 风格）。
 *
 * - 初始按窗口等高显示，比例保留（长图/超宽图裁切到窗口内）；
 * - 单击关闭；
 * - 双击以点击处为中心放大 [DOUBLE_TAP_FACTOR] 倍，再双击回到窗口等高；
 * - 滚轮以鼠标位置为锚点缩放；
 * - 按住拖动平移（鼠标与触摸通用）。
 */
export function ImageViewer({ src, onClose }: ImageViewerProps) {
  // 图片原图的自然尺寸，加载完成后才知道
  const natural = React.useRef({ width: 0, height: 0 });
  // 基准缩放：把原图缩放到与窗口等高
  const [baseScale, setBaseScale] = React.useState(1);
  // 当前缩放与平移
  const [view, setView] = React.useState({ scale: 1, x: 0, y: 0 });
  const viewRef = React.useRef(view);
  viewRef.current = view;
  const draggingRef = React.useRef<{
    pointerId: number;
    startX: number;
    startY: number;
    originX: number;
    originY: number;
    moved: boolean;
  } | null>(null);
  const lastTapRef = React.useRef({ time: 0, x: 0, y: 0 });
  const closeTimerRef = React.useRef<number | null>(null);

  // 视口尺寸变化时重算基准（保持当前相对倍率）
  React.useEffect(() => {
    const update = () => {
      if (natural.current.height <= 0) return;
      const nextBase =
        (window.innerHeight * DEFAULT_VIEWPORT_HEIGHT_RATIO) / natural.current.height;
      setBaseScale(nextBase);
      setView((current) => {
        const ratio = baseScale > 0 ? current.scale / baseScale : 1;
        return { ...current, scale: clamp(nextBase * ratio, nextBase * 0.6, nextBase * MAX_SCALE_FACTOR) };
      });
    };
    update();
    window.addEventListener("resize", update);
    return () => window.removeEventListener("resize", update);
    // baseScale 只用于换算倍率，变化不需要重新绑定
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 组件卸载时清掉延迟关闭，避免关到别的图片
  React.useEffect(() => {
    return () => {
      if (closeTimerRef.current !== null) window.clearTimeout(closeTimerRef.current);
    };
  }, []);

  /** 以视口坐标 (clientX, clientY) 为锚点缩放，锚点下的像素保持不动 */
  const zoomAt = React.useCallback((clientX: number, clientY: number, factor: number) => {
    setView((current) => {
      const nextScale = clamp(current.scale * factor, baseScale * 0.6, baseScale * MAX_SCALE_FACTOR);
      const applied = nextScale / current.scale;
      const px = clientX - window.innerWidth / 2;
      const py = clientY - window.innerHeight / 2;
      return {
        scale: nextScale,
        x: px - (px - current.x) * applied,
        y: py - (py - current.y) * applied,
      };
    });
  }, [baseScale]);

  // 滚轮缩放（替代双指缩放），必须用非 passive 监听才能阻止页面滚动
  React.useEffect(() => {
    const handleWheel = (event: WheelEvent) => {
      event.preventDefault();
      zoomAt(event.clientX, event.clientY, event.deltaY < 0 ? 1.12 : 1 / 1.12);
    };
    window.addEventListener("wheel", handleWheel, { passive: false });
    return () => window.removeEventListener("wheel", handleWheel);
  }, [zoomAt]);

  const handlePointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (event.button !== 0 && event.pointerType === "mouse") return;
    event.currentTarget.setPointerCapture(event.pointerId);
    draggingRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      originX: viewRef.current.x,
      originY: viewRef.current.y,
      moved: false,
    };
  };

  const handlePointerMove = (event: React.PointerEvent<HTMLDivElement>) => {
    const drag = draggingRef.current;
    if (!drag || drag.pointerId !== event.pointerId) return;
    const dx = event.clientX - drag.startX;
    const dy = event.clientY - drag.startY;
    if (!drag.moved && Math.hypot(dx, dy) > 4) drag.moved = true;
    if (drag.moved) {
      setView((current) => ({ ...current, x: drag.originX + dx, y: drag.originY + dy }));
    }
  };

  const handlePointerUp = (event: React.PointerEvent<HTMLDivElement>) => {
    const drag = draggingRef.current;
    if (!drag || drag.pointerId !== event.pointerId) return;
    draggingRef.current = null;
    if (drag.moved) return;

    // 没拖动才当作点击：先判断是不是双击
    const now = Date.now();
    const last = lastTapRef.current;
    const isDoubleTap =
      now - last.time < DOUBLE_TAP_WINDOW && Math.hypot(event.clientX - last.x, event.clientY - last.y) < 40;

    if (isDoubleTap) {
      if (closeTimerRef.current !== null) {
        window.clearTimeout(closeTimerRef.current);
        closeTimerRef.current = null;
      }
      lastTapRef.current = { time: 0, x: 0, y: 0 };
      if (viewRef.current.scale > baseScale * 1.05) {
        setView({ scale: baseScale, x: 0, y: 0 });
      } else {
        zoomAt(event.clientX, event.clientY, DOUBLE_TAP_FACTOR);
      }
      return;
    }

    lastTapRef.current = { time: now, x: event.clientX, y: event.clientY };
    // 延迟关闭，给双击留判定时间
    closeTimerRef.current = window.setTimeout(() => {
      closeTimerRef.current = null;
      if (lastTapRef.current.time === now) onClose();
    }, DOUBLE_TAP_WINDOW);
  };

  const content = (
    <div
      className="fixed inset-0 z-[100] flex touch-none select-none items-center justify-center overflow-hidden bg-black/80"
      onPointerDown={handlePointerDown}
      onPointerMove={handlePointerMove}
      onPointerUp={handlePointerUp}
      onPointerCancel={() => {
        draggingRef.current = null;
      }}
    >
      <img
        alt=""
        className="absolute left-1/2 top-1/2 max-w-none origin-center"
        draggable={false}
        onLoad={(event) => {
          natural.current = {
            width: event.currentTarget.naturalWidth,
            height: event.currentTarget.naturalHeight,
          };
          const nextBase =
            (window.innerHeight * DEFAULT_VIEWPORT_HEIGHT_RATIO) / natural.current.height;
          setBaseScale(nextBase);
          setView({ scale: nextBase, x: 0, y: 0 });
        }}
        src={src}
        style={{
          width: natural.current.width || undefined,
          height: natural.current.height || undefined,
          transform: `translate(calc(-50% + ${view.x}px), calc(-50% + ${view.y}px)) scale(${view.scale})`,
        }}
      />
      {/* 右上角退出：小图时单击空白也能关，但靠边时不好点，留一个明确入口 */}
      <button
        aria-label="关闭"
        className="absolute right-3 top-3 z-10 flex size-9 items-center justify-center rounded-full bg-black/50 text-white backdrop-blur transition-colors hover:bg-black/70"
        onClick={(event) => {
          event.stopPropagation();
          onClose();
        }}
        onPointerDown={(event) => {
          event.stopPropagation();
        }}
        onPointerUp={(event) => {
          event.stopPropagation();
        }}
        type="button"
      >
        <X className="size-5" />
      </button>
    </div>
  );

  if (typeof document === "undefined") return content;
  // 挂到 body：输入框等祖先容器有 backdrop-blur / transform，fixed 会被限制在容器里
  return createPortal(content, document.body);
}
