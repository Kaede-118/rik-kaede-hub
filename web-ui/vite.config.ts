import { fileURLToPath, URL } from "node:url";

import { reactRouter } from "@react-router/dev/vite";
import tailwindcss from "@tailwindcss/vite";
import { defineConfig, type Plugin } from "vite";
import tsconfigPaths from "vite-tsconfig-paths";
import svgr from "vite-plugin-svgr";

/**
 * 把 mermaid 整个换成空实现。
 *
 * streamdown 硬依赖 mermaid 并在流式重渲染时反复解析图表，会触发
 * React #310（hook 数量不一致）把整页打进错误边界。`resolve.alias`
 * 盖不住它的子路径动态 import，只有在 resolveId 阶段拦截才行。
 */
function stubMermaid(): Plugin {
  const stub = fileURLToPath(new URL("./app/lib/mermaid-stub.ts", import.meta.url));
  // streamdown 自己还带一个 Mermaid 渲染组件（dist/mermaid-<HASH>.js，从内部 chunk 里
  // re-export Mermaid），它不经过 "mermaid" 这个包名，光靠下面是拦不住的。
  const componentStub = fileURLToPath(
    new URL("./app/lib/streamdown-mermaid-stub.tsx", import.meta.url),
  );
  return {
    name: "stub-mermaid",
    enforce: "pre",
    resolveId(source, importer) {
      if (source === "mermaid" || source.startsWith("mermaid/")) return stub;
      // streamdown 内部的 mermaid 组件：换成只显示源码的纯组件，避免它带 hooks 的渲染
      if (importer && importer.includes("streamdown") && /mermaid/i.test(source)) {
        return componentStub;
      }
      return null;
    },
  };
}

export default defineConfig({
  plugins: [stubMermaid(), tailwindcss(), reactRouter(), tsconfigPaths(), svgr()],
  resolve: {
    // streamdown 硬依赖 mermaid，且是用**子路径**动态 import 的
    // （mermaid/dist/... 之类），单一字符串 alias 盖不住，
    // 结果 mermaid 还是被打成 chunk、在流式重渲染时触发 React #310。
    // 这里用正则把 mermaid 及其所有子路径都指到空实现。
    alias: [
      {
        find: /^mermaid(\/.*)?$/,
        replacement: fileURLToPath(new URL("./app/lib/mermaid-stub.ts", import.meta.url)),
      },
    ],
  },
  server: {
    proxy: {
      "/api": {
        target: "http://localhost:8080",
        changeOrigin: true,
      },
    },
  },
});
