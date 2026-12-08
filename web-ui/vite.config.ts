import { fileURLToPath, URL } from "node:url";

import { reactRouter } from "@react-router/dev/vite";
import tailwindcss from "@tailwindcss/vite";
import { defineConfig } from "vite";
import tsconfigPaths from "vite-tsconfig-paths";
import svgr from "vite-plugin-svgr";

export default defineConfig({
  plugins: [tailwindcss(), reactRouter(), tsconfigPaths(), svgr()],
  resolve: {
    alias: {
      // streamdown 硬依赖 mermaid 并静态打包：它会在流式重渲染时反复解析图表，
      // 而本项目的 Markdown 已把 ```mermaid 降级成普通代码块，用不到它。
      mermaid: fileURLToPath(new URL("./app/lib/mermaid-stub.ts", import.meta.url)),
    },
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
