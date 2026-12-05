/*
 * 危险操作确认框统一封装（F14）。
 * 背景：ElMessageBox 默认 autofocus 落在「确定」按钮上，删除类危险操作里
 * 手滑回车会直接触发不可逆动作；这里统一关掉自动聚焦，把「确认」变回
 * 一个显式动作。确认/取消的 Promise 契约与 ElMessageBox.confirm 一致：
 * 确认 resolve、取消/关闭 reject，调用方沿用 try/catch 写法。
 */

import { ElMessageBox } from 'element-plus'

/**
 * 危险操作（删除等不可逆动作）确认框：warning 图标 + 关闭自动聚焦。
 * Element Plus 2.9 已原生支持 autofocus 选项（见 message-box.type.d.ts），
 * 无需 distinguishCancelAndClose 等替代方案。
 * @param message 确认正文（说明后果）
 * @param title 确认框标题（如「删除评论」）
 * @returns 确认时 resolve；取消或右上角关闭时 reject（由调用方 catch 短路）
 */
export function confirmDanger(message: string, title: string): Promise<void> {
  return ElMessageBox.confirm(message, title, {
    type: 'warning',
    autofocus: false,
  }).then(() => undefined)
}
