/*
 * 工具说明：危险操作二次确认统一封装（F14）。
 * 危险类确认（下架 / 禁用 / 删除 / 全量触发等不可逆或影响面大的操作）统一走 confirmDanger，
 * 保证确认按钮不自动抢焦点，键盘用户读完文案前误触回车不会直接执行危险动作。
 */

import { ElMessageBox } from 'element-plus'

/**
 * 危险操作二次确认（F14）：封装 ElMessageBox.confirm 并关闭弹窗默认自动聚焦。
 * autofocus: false 为 Element Plus 2.9 已支持的 MessageBox 选项（2.2.16 起提供）；
 * 若未来降级到不认识该选项的版本，行为会退回「焦点落在确认按钮」，届时需改用
 * mount 自定义内容或 didOpen 钩子手动移焦，本函数是唯一需要改动的地方。
 * @param message 确认文案（说明影响面与后果）
 * @param title 弹窗标题（如「下架确认」「删除确认」）
 * @returns 用户点击确认时 resolve，取消时 reject（与 ElMessageBox.confirm 一致，调用方 await + try/catch）
 */
export function confirmDanger(message: string, title: string) {
  return ElMessageBox.confirm(message, title, { type: 'warning', autofocus: false })
}
