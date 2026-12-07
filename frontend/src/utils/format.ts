import MarkdownIt from 'markdown-it'

// 不允许原始 HTML，防止回答或资料中的脚本被执行
const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

/**
 * 渲染 Markdown，并把 [1]、[2][3] 这样的引用编号变成可点击的标记。
 * 只有 validRefs 中存在的编号才会变成标记，模型编造的编号原样保留。
 */
export function renderAnswer(text: string, validRefs: number[] = []): string {
  const html = md.render(text || '')
  return html.replace(/\[(\d+(?:\s*[,，、]\s*\d+)*)\]/g, (raw, group: string) => {
    const refs = group.split(/\s*[,，、]\s*/)
    if (!refs.every((n) => validRefs.includes(Number(n)))) return raw
    return refs.map((n) => `<span class="cite" data-ref="${n}">${n}</span>`).join('')
  })
}

export function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

export function formatTime(iso: string): string {
  const d = new Date(iso)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** 格式化回答耗时：小于 1 分钟显示秒，满 1 分钟显示分秒 */
export function formatDuration(ms: number): string {
  if (ms < 1000) return `${Math.max(0.1, ms / 1000).toFixed(1)} 秒`
  const sec = ms / 1000
  if (sec < 60) return `${sec.toFixed(1)} 秒`
  const mins = Math.floor(sec / 60)
  const rem = Math.round(sec % 60)
  return rem ? `${mins} 分 ${rem} 秒` : `${mins} 分钟`
}

/** 格式化消息对话时间：近 24 小时内显示相对时间，更早显示日期时间 */
export function formatRelativeTime(iso?: string, nowMs = Date.now()): string {
  if (!iso) return ''
  const ts = Date.parse(iso)
  if (Number.isNaN(ts)) return ''
  const diffSec = Math.max(0, Math.floor((nowMs - ts) / 1000))
  if (diffSec < 60) return '刚刚'
  const diffMin = Math.floor(diffSec / 60)
  if (diffMin < 60) return `${diffMin} 分钟前`
  const diffHour = Math.floor(diffMin / 60)
  if (diffHour < 24) return `${diffHour} 小时前`
  const d = new Date(ts)
  const now = new Date(nowMs)
  const pad = (n: number) => String(n).padStart(2, '0')
  const hm = `${pad(d.getHours())}:${pad(d.getMinutes())}`
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1)
  if (
    d.getFullYear() === yesterday.getFullYear() &&
    d.getMonth() === yesterday.getMonth() &&
    d.getDate() === yesterday.getDate()
  ) {
    return `昨天 ${hm}`
  }
  const year = d.getFullYear() === now.getFullYear() ? '' : `${d.getFullYear()}年`
  return `${year}${d.getMonth() + 1}月${d.getDate()}日 ${hm}`
}
