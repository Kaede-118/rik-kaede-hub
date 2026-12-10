/**
 * token 数量的统一口径，与移动端 `utils/StringUtils.kt` 的 `formatTokens()` 完全一致：
 *
 * - <1000 → 整数，**不带小数**（token 本来就是整数，不要写 856.0）；
 * - 1000 ~ 999_999 → `x.xK`，**固定一位小数**（四舍五入）：不会出现 1K / 1.25K 这种宽度不齐的写法；
 * - ≥1_000_000 → `x.xM`，同样固定一位小数；
 * - **再往上不换单位**：不写 G／B，超过 1000M 也照样是 `1250.0M`；
 * - 负数只可能是脏数据，按 0 处理。
 *
 * 改动这里必须同步 Kotlin 那份，否则两端用量行又会各写一套。
 */
export function formatTokens(value: number): string {
  const safe = Number.isFinite(value) ? Math.max(value, 0) : 0;
  if (safe >= 1_000_000) return (safe / 1_000_000).toFixed(1) + "M";
  if (safe >= 1_000) return (safe / 1_000).toFixed(1) + "K";
  return String(Math.round(safe));
}
