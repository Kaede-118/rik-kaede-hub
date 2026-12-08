/**
 * mermaid 的空实现。
 *
 * streamdown 把 mermaid@11 作为硬依赖静态打包进主包，即使我们不渲染图表，它也会在流式重渲染时
 * 反复执行解析（实测 50 秒生成期间吃掉约 7.3 秒 CPU）。项目里 Markdown 已在预处理阶段把
 * ```mermaid 降级成普通代码块，需要看图时走工作台预览（iframe 内从 esm.sh 加载），
 * 所以这里给 streamdown 一个不报错、不做任何工作的替身。
 */
const mermaidStub = {
  initialize: () => {},
  parse: async () => true,
  render: async () => ({ svg: "" }),
  registerIconPacks: () => {},
  version: "stub",
};

export default mermaidStub;
export { mermaidStub as mermaid };
