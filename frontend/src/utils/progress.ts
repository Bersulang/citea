import { reactive } from 'vue'

/**
 * 顶部加载进度条的状态。路由切换（含按需加载页面代码）时显示；
 * 很快完成的切换不显示，避免闪烁。
 */
export const progress = reactive({ visible: false, value: 0 })

let showTimer: number | undefined
let tickTimer: number | undefined
let hideTimer: number | undefined

export function startProgress() {
  clearTimeout(showTimer)
  clearTimeout(hideTimer)
  clearInterval(tickTimer)
  showTimer = window.setTimeout(() => {
    progress.visible = true
    progress.value = 12
    // 越接近终点走得越慢，但不会自己走到头
    tickTimer = window.setInterval(() => {
      progress.value += (90 - progress.value) * 0.12
    }, 180)
  }, 120)
}

export function doneProgress() {
  clearTimeout(showTimer)
  clearInterval(tickTimer)
  if (!progress.visible) return
  progress.value = 100
  hideTimer = window.setTimeout(() => {
    progress.visible = false
    progress.value = 0
  }, 260)
}
