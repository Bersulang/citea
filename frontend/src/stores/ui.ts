import { defineStore } from 'pinia'
import { computed, ref, watch } from 'vue'

const NARROW = 768
const KEY = 'kbqa_sidebar_collapsed'
const MODE_KEY = 'kbqa_default_mode'
const THEME_KEY = 'kbqa_theme'
const META_KEY = 'kbqa_show_meta'

export type ThemeMode = 'system' | 'light' | 'dark'
export type SettingsTab = 'general' | 'models' | 'account' | 'about'

/**
 * 界面布局与偏好状态。
 * 宽屏：侧边栏可完全收起，鼠标贴近左边缘或顶栏展开按钮时悬浮预览；
 * 窄屏：侧边栏为从左侧滑出的抽屉。
 */
export const useUiStore = defineStore('ui', () => {
  const narrow = ref(window.innerWidth < NARROW)
  const collapsed = ref(readCollapsed())
  const mobileOpen = ref(false)

  // ---------- 悬浮预览侧边栏（宽屏完全收起时） ----------
  const peeking = ref(false)
  const peekLocks = ref<Set<string>>(new Set())
  let openTimer: number | undefined
  let closeTimer: number | undefined

  const peekLocked = computed(() => peekLocks.value.size > 0)

  function clearPeekTimers() {
    clearTimeout(openTimer)
    clearTimeout(closeTimer)
  }

  function requestPeekOpen(delay = 110) {
    if (narrow.value || !collapsed.value) return
    clearTimeout(closeTimer)
    if (peeking.value) return
    clearTimeout(openTimer)
    if (delay <= 0) peeking.value = true
    else openTimer = window.setTimeout(() => (peeking.value = true), delay)
  }

  function requestPeekClose(delay = 220) {
    clearTimeout(openTimer)
    if (!peeking.value || peekLocked.value) return
    clearTimeout(closeTimer)
    if (delay <= 0) peeking.value = false
    else closeTimer = window.setTimeout(() => {
      if (!peekLocked.value) peeking.value = false
    }, delay)
  }

  function cancelPeekClose() {
    clearTimeout(closeTimer)
  }

  function setPeekLock(key: string, locked: boolean) {
    const next = new Set(peekLocks.value)
    if (locked) next.add(key)
    else next.delete(key)
    peekLocks.value = next
    if (locked) clearTimeout(closeTimer)
  }

  window.addEventListener('resize', () => {
    narrow.value = window.innerWidth < NARROW
    if (!narrow.value) mobileOpen.value = false
    if (narrow.value) {
      clearPeekTimers()
      peeking.value = false
    }
  })

  watch(collapsed, (v) => {
    if (!v) {
      clearPeekTimers()
      peeking.value = false
    }
    try {
      localStorage.setItem(KEY, v ? '1' : '0')
    } catch {
      /* 无法持久化时仅本次有效 */
    }
  })

  // ---------- 主题外观（支持 View Transitions 圆形波纹扩散过渡） ----------
  const theme = ref<ThemeMode>(readTheme())
  const mql = window.matchMedia?.('(prefers-color-scheme: dark)')

  function isDarkMode(mode: ThemeMode) {
    return mode === 'dark' || (mode === 'system' && !!mql?.matches)
  }

  function applyTheme(mode: ThemeMode = theme.value) {
    const dark = isDarkMode(mode)
    if (dark) document.documentElement.setAttribute('theme-mode', 'dark')
    else document.documentElement.removeAttribute('theme-mode')
  }

  let fallbackTimer: number | undefined
  function setTheme(next: ThemeMode, ev?: MouseEvent) {
    if (next === theme.value) return
    const curDark = document.documentElement.getAttribute('theme-mode') === 'dark'
    const nextDark = isDarkMode(next)
    if (curDark === nextDark) {
      theme.value = next
      return
    }

    const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
    const startVT = (document as Document & {
      startViewTransition?: (cb: () => void) => { ready: Promise<void> }
    }).startViewTransition

    if (!reduceMotion && typeof startVT === 'function') {
      const x = ev?.clientX ?? window.innerWidth / 2
      const y = ev?.clientY ?? window.innerHeight / 2
      const endRadius = Math.hypot(
        Math.max(x, window.innerWidth - x),
        Math.max(y, window.innerHeight - y),
      )
      const vt = startVT.call(document, () => {
        theme.value = next
        applyTheme(next)
      })
      vt.ready
        .then(() => {
          document.documentElement.animate(
            {
              clipPath: [
                `circle(0px at ${x}px ${y}px)`,
                `circle(${endRadius}px at ${x}px ${y}px)`,
              ],
            },
            {
              duration: 480,
              easing: 'cubic-bezier(0.22, 1, 0.36, 1)',
              pseudoElement: '::view-transition-new(root)',
            },
          )
        })
        .catch(() => {})
      return
    }

    // 兜底：无 View Transitions API 时使用全站色值平滑过渡
    clearTimeout(fallbackTimer)
    document.documentElement.classList.add('theme-transition')
    theme.value = next
    applyTheme(next)
    fallbackTimer = window.setTimeout(() => {
      document.documentElement.classList.remove('theme-transition')
    }, 420)
  }

  applyTheme()
  mql?.addEventListener?.('change', () => {
    if (theme.value === 'system') applyTheme()
  })

  watch(theme, (v) => {
    applyTheme(v)
    try {
      localStorage.setItem(THEME_KEY, v)
    } catch {
      /* 忽略 */
    }
  })

  // ---------- 设置对话框 ----------
  const settingsOpen = ref(false)
  const settingsTab = ref<SettingsTab>('general')

  function openSettings(tab: SettingsTab = 'general') {
    settingsTab.value = tab
    settingsOpen.value = true
  }

  // 默认检索方式（设置 → 常规）
  const defaultMode = ref(readMode())
  watch(defaultMode, (v) => {
    try {
      localStorage.setItem(MODE_KEY, v)
    } catch {
      /* 忽略 */
    }
  })

  // 是否展示回答底部的模型名与耗时（设置 → 常规）
  const showMeta = ref(readShowMeta())
  watch(showMeta, (v) => {
    try {
      localStorage.setItem(META_KEY, v ? '1' : '0')
    } catch {
      /* 忽略 */
    }
  })

  function toggleSidebar() {
    if (narrow.value) {
      mobileOpen.value = !mobileOpen.value
    } else {
      clearPeekTimers()
      peeking.value = false
      collapsed.value = !collapsed.value
    }
  }

  return {
    narrow,
    collapsed,
    mobileOpen,
    peeking,
    peekLocked,
    requestPeekOpen,
    requestPeekClose,
    cancelPeekClose,
    setPeekLock,
    toggleSidebar,
    theme,
    setTheme,
    settingsOpen,
    settingsTab,
    openSettings,
    defaultMode,
    showMeta,
  }
})

function readCollapsed() {
  try {
    return localStorage.getItem(KEY) === '1'
  } catch {
    return false
  }
}

function readMode() {
  try {
    const v = localStorage.getItem(MODE_KEY)
    return v === 'bm25' || v === 'none' ? v : 'vector'
  } catch {
    return 'vector'
  }
}

function readTheme(): ThemeMode {
  try {
    const v = localStorage.getItem(THEME_KEY)
    return v === 'light' || v === 'dark' || v === 'system' ? v : 'system'
  } catch {
    return 'system'
  }
}

function readShowMeta() {
  try {
    const v = localStorage.getItem(META_KEY)
    return v === null ? true : v === '1'
  } catch {
    return true
  }
}
