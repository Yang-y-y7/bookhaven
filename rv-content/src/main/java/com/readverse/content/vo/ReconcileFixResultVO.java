package com.readverse.content.vo;

import java.util.List;

/**
 * 一键修正结果：检出多少差异、实际修正多少户、逐户修正明细。
 *
 * @param checked 检出的差异账户数（第二次修正应为 0）
 * @param fixed   实际写入修正流水的账户数
 * @param details 逐户明细，形如 {@code user=1 balance=100 -> ledger=95}
 */
public record ReconcileFixResultVO(int checked, int fixed, List<String> details) {
}
