/*
 * 门户通用格式化工具（F26 千分位口径收敛 + F7 兑换说明安全解析）。
 * 说明：Home.vue / Rankings.vue 的本地 formatScore 已迁移收敛到本文件的
 * formatNumber，全站数字展示单一口径。
 */

/**
 * 数字展示统一口径：≥10000 折算为「x.xw」，否则按千分位分隔输出。
 * @param value 原始数值（允许 string/number/null/undefined，空值与非法值按 0 处理）
 * @returns 格式化后的展示串，如 123456 → "12.3w"、1234 → "1,234"
 */
export function formatNumber(value: number | string | null | undefined): string {
  const n = Number(value || 0)
  // 非有限数（NaN/Infinity）兜底为 0，避免页面出现 "NaN"
  if (!Number.isFinite(n)) return (0).toLocaleString()
  if (n >= 10000) return (n / 10000).toFixed(1) + 'w'
  return n.toLocaleString()
}

/**
 * 安全解析商品 configJson 中的 note 字段，供兑换说明等场景展示。
 * 解析失败、非字符串输入或无有效 note 时回退固定文案，绝不再渲染 JSON 原文。
 * @param configJson 商品配置 JSON 串（脏数据容忍）
 * @param fallback 兜底文案，默认「详见兑换说明」
 * @returns note 文案或兜底文案
 */
export function formatConfigNote(configJson: unknown, fallback = '详见兑换说明'): string {
  if (typeof configJson !== 'string' || !configJson.trim()) return fallback
  try {
    const parsed = JSON.parse(configJson) as { note?: unknown } | null
    const note = parsed?.note
    return typeof note === 'string' && note.trim() ? note : fallback
  } catch {
    // JSON 损坏等解析异常一律走兜底文案
    return fallback
  }
}
