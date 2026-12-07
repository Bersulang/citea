import { DialogPlugin } from 'tdesign-vue-next'

interface ConfirmOptions {
  header: string
  body: string
  confirmText?: string
  danger?: boolean
}

/** 二次确认弹窗：确认返回 true，取消或关闭返回 false。 */
export function confirm({ header, body, confirmText = '确定', danger = false }: ConfirmOptions): Promise<boolean> {
  return new Promise((resolve) => {
    const dialog = DialogPlugin.confirm({
      header,
      body,
      theme: danger ? 'danger' : 'warning',
      confirmBtn: { content: confirmText, theme: danger ? 'danger' : 'primary' },
      cancelBtn: '取消',
      onConfirm: () => {
        dialog.destroy()
        resolve(true)
      },
      onClose: () => {
        dialog.destroy()
        resolve(false)
      },
    })
  })
}
