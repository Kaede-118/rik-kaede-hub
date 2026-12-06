import type { CostSetting, TokenUsage } from "~/types";

/** 是否配置过任意一个单价 */
export function isCostConfigured(setting?: CostSetting | null): boolean {
  if (!setting) return false;
  return (
    setting.cachePricePerMillion > 0 ||
    setting.inputPricePerMillion > 0 ||
    setting.outputPricePerMillion > 0
  );
}

/** 按「元 / 百万 token」估算用量的成本 */
export function estimatedCost(usage: TokenUsage, setting?: CostSetting | null): number {
  if (!isCostConfigured(setting) || !setting) return 0;
  const cached = Math.max(usage.cachedTokens ?? 0, 0);
  const input = Math.max(usage.promptTokens - cached, 0);
  const output = Math.max(usage.completionTokens, 0);
  return (
    (cached * setting.cachePricePerMillion +
      input * setting.inputPricePerMillion +
      output * setting.outputPricePerMillion) /
    1_000_000
  );
}

/** 人民币显示：按数量级自适应小数位 */
export function formatCost(value: number): string {
  if (value <= 0) return "¥0";
  if (value < 0.01) return `¥${value.toFixed(4)}`;
  if (value < 1) return `¥${value.toFixed(3)}`;
  return `¥${value.toFixed(2)}`;
}
