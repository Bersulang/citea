<script setup lang="ts">
import { computed, h, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import {
  AddIcon,
  ArrowDownIcon,
  CheckCircleFilledIcon,
  CheckIcon,
  ChevronDownIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  CloseIcon,
  CopyIcon,
  EditIcon,
  ErrorCircleFilledIcon,
  FileIcon,
  LightbulbIcon,
  LoadingIcon,
  MoreIcon,
  RefreshIcon,
  SearchIcon,
  UploadIcon,
} from 'tdesign-icons-vue-next'
import {
  docApi,
  sessionApi,
  type ChunkDetail,
  type Doc,
  type DocStatus,
  type Kb,
  type Message,
  type MessageStatus,
} from '../api'
import { streamChat, streamRegenerate, type ChatHandlers, type Source } from '../api/chat'
import { formatDuration, formatRelativeTime, formatTime, renderAnswer } from '../utils/format'
import { useSystemStore } from '../stores/system'
import { useWorkspaceStore } from '../stores/workspace'
import { useSessionStore } from '../stores/sessions'
import { useAuthStore } from '../stores/auth'
import { useUiStore } from '../stores/ui'
import { useModelStore } from '../stores/models'
import { confirm } from '../utils/confirm'
import TopBar from '../components/TopBar.vue'
import KbPicker from '../components/KbPicker.vue'
import ModelPicker from '../components/ModelPicker.vue'
import { ACCEPT, ACCEPT_TEXT, isAccepted } from '../utils/files'

interface SourceItem {
  refNo: number
  chunkId: number | null
  docName: string
  chunkIndex: number
  headingPath?: string
  score?: number
  snippet?: string
  cited: boolean
}

interface ViewMessage {
  key: string
  id?: number
  parentId?: number
  role: 'USER' | 'ASSISTANT'
  content: string
  reasoning?: string
  reasoningMs?: number
  thinkingOpen?: boolean
  thinkingUserToggled?: boolean
  thinkingStartedAt?: number
  status: MessageStatus
  mode?: string
  rewrittenQuery?: string | null
  latencyMs?: number
  sources: SourceItem[]
  /** 生成回答的模型名称 */
  model?: string
  /** 消息时间（ISO 字符串），用于时间分隔线与底部对话时间展示 */
  at?: string
  /** 仅 ASSISTANT 槽位使用：同一用户提问下的多版本回答列表 */
  versions?: ViewMessage[]
  /** 当前展示的回答版本下标 */
  versionIndex?: number
}

interface UploadItem {
  key: string
  name: string
  docId?: number
  status: 'UPLOADING' | DocStatus
  error?: string
}

const MODES = [
  { value: 'vector', label: '语义检索', desc: '按意思匹配资料，推荐使用' },
  { value: 'bm25', label: '关键词检索', desc: '按字面关键词匹配资料' },
  { value: 'none', label: '直接问答', desc: '不查资料，仅用于对照' },
]
const STATUS_TEXT: Partial<Record<MessageStatus, string>> = {
  NO_EVIDENCE: '未找到依据',
  STOPPED: '已停止',
  FAILED: '生成失败',
}

const route = useRoute()
const router = useRouter()
const kbId = Number(route.params.kbId)
const system = useSystemStore()
const ws = useWorkspaceStore()
const sessions = useSessionStore()
const auth = useAuthStore()
const ui = useUiStore()
const models = useModelStore()
const maxLen = computed(() => system.info?.maxQuestionLength ?? 0)

const kb = ref<Kb>()
const sessionId = ref<number | null>(route.params.sessionId ? Number(route.params.sessionId) : null)
const messages = ref<ViewMessage[]>([])
const loadingMessages = ref(false)
const question = ref('')
const mode = ref(ui.defaultMode)
const streaming = ref(false)
const nowTick = ref(Date.now())
const clockNow = ref(Date.now())
let tickTimer: number | undefined
let clockTimer: number | undefined
const selectedKey = ref<string>()
const scroller = ref<HTMLElement>()
const textarea = ref<{ focus: () => void }>()
const composerEl = ref<HTMLElement>()
const atBottom = ref(true)
let controller: AbortController | null = null

function activeReply(m: ViewMessage): ViewMessage {
  if (m.role === 'ASSISTANT' && m.versions?.length) {
    return m.versions[m.versionIndex ?? 0] ?? m.versions[m.versions.length - 1]
  }
  return m
}

const isEmpty = computed(() => !messages.value.length && !loadingMessages.value)
const selected = computed(() => {
  for (const m of messages.value) {
    if (m.key === selectedKey.value) return activeReply(m)
    const found = m.versions?.find((v) => v.key === selectedKey.value)
    if (found) return found
  }
  return undefined
})
const modeLabel = computed(() => MODES.find((m) => m.value === mode.value)?.label)
const displayName = computed(() => auth.user?.nickname || auth.user?.username || '')

// ---------- 加载 ----------

async function loadKb() {
  const list = await ws.loadKbs()
  kb.value = list.find((k) => k.id === kbId)
  return kb.value
}

function fromServer(m: Message): ViewMessage {
  return {
    key: `m${m.id}`,
    id: m.id,
    parentId: m.parentId ?? undefined,
    role: m.role,
    content: m.content,
    reasoning: m.reasoning || undefined,
    reasoningMs: m.reasoningMs ?? undefined,
    thinkingOpen: false,
    status: m.status,
    mode: m.retrievalMode,
    rewrittenQuery: m.rewrittenQuery,
    latencyMs: m.latencyMs,
    at: m.createdAt,
    model: m.modelVersion,
    sources: (m.citations ?? []).map((c) => ({
      refNo: c.refNo,
      chunkId: c.chunkId,
      docName: c.docName,
      chunkIndex: c.chunkIndex,
      score: c.score,
      cited: true,
    })),
  }
}

/** 将服务端消息按 parentId 归并为“每轮提问一个回答槽位（内含多版本）” */
function groupMessages(raw: Message[]): ViewMessage[] {
  const out: ViewMessage[] = []
  const byParent = new Map<number, ViewMessage>()
  let lastUserId: number | undefined
  for (const item of raw) {
    const vm = fromServer(item)
    if (item.role === 'USER') {
      lastUserId = item.id
      out.push(vm)
      continue
    }
    const pid = item.parentId ?? lastUserId
    vm.parentId = pid
    const existing = pid != null ? byParent.get(pid) : undefined
    if (existing && existing.versions) {
      existing.versions.push(vm)
      if (item.active !== false) existing.versionIndex = existing.versions.length - 1
    } else {
      const slot: ViewMessage = {
        ...vm,
        key: pid != null ? `slot-${pid}` : `slot-${vm.key}`,
        versions: [vm],
        versionIndex: 0,
      }
      if (pid != null) byParent.set(pid, slot)
      out.push(slot)
    }
  }
  return out
}

async function loadMessages() {
  panelOpen.value = false
  expandedRef.value = null
  if (!sessionId.value) {
    messages.value = []
    return
  }
  const id = sessionId.value
  loadingMessages.value = true
  try {
    const list = groupMessages(await sessionApi.messages(id))
    if (id !== sessionId.value) return
    messages.value = list
    const lastAi = [...list].reverse().find((m) => m.role === 'ASSISTANT')
    selectedKey.value = lastAi ? activeReply(lastAi).key : undefined
  } finally {
    loadingMessages.value = false
  }
  scrollToBottom(true)
}

// 侧边栏切换对话、点击“新对话”时路由参数变化
watch(
  () => route.params.sessionId,
  (v) => {
    const id = v ? Number(v) : null
    if (id === sessionId.value) return
    if (streaming.value) stop()
    sessionId.value = id
    loadMessages()
    focusInput()
  },
)

// ---------- 提问与流式消费（新提问与原地重新回答共用） ----------

function buildStreamHandlers(
  live: ViewMessage,
  opts?: { user?: ViewMessage; slot?: ViewMessage; followScroll?: boolean },
): ChatHandlers {
  return {
    onStart: (d) => {
      if (opts?.user) opts.user.id = d.user_message_id
      if (opts?.slot) opts.slot.parentId = d.parent_id ?? d.user_message_id
      live.id = d.assistant_message_id
      live.parentId = d.parent_id ?? d.user_message_id
    },
    onMeta: (d) => {
      live.rewrittenQuery = d.rewritten_query
      live.sources = d.sources.map((s: Source) => ({
        refNo: s.ref_no,
        chunkId: s.chunk_id,
        docName: s.doc_name,
        chunkIndex: s.chunk_index,
        headingPath: s.heading_path,
        score: s.score,
        snippet: s.snippet,
        cited: false,
      }))
    },
    onReasoning: (text) => {
      if (!live.thinkingStartedAt) {
        live.thinkingStartedAt = Date.now()
        if (!live.thinkingUserToggled) live.thinkingOpen = true
      }
      live.reasoning = (live.reasoning ?? '') + text
      nextTick(() => {
        const box = document.getElementById(`think-${live.key}`)
        if (box) box.scrollTop = box.scrollHeight
      })
      if (opts?.followScroll !== false) scrollToBottom()
    },
    onToken: (text) => {
      if (live.thinkingStartedAt && live.reasoningMs == null) {
        live.reasoningMs = Date.now() - live.thinkingStartedAt
      }
      if (live.reasoning && !live.thinkingUserToggled && live.thinkingOpen) {
        live.thinkingOpen = false
      }
      live.content += text
      if (opts?.followScroll !== false) scrollToBottom()
    },
    onDone: (d) => {
      live.status = d.status === 'NO_EVIDENCE' ? 'NO_EVIDENCE' : 'DONE'
      live.latencyMs = d.latency_ms
      if (d.reasoning_ms != null) live.reasoningMs = d.reasoning_ms
      else if (live.thinkingStartedAt && live.reasoningMs == null) {
        live.reasoningMs = Date.now() - live.thinkingStartedAt
      }
      if (live.reasoning && !live.thinkingUserToggled) live.thinkingOpen = false
      live.model = d.model ?? undefined
      live.sources.forEach((s) => (s.cited = d.citations.includes(s.refNo)))
    },
    onError: (message) => {
      live.status = 'FAILED'
      MessagePlugin.error(message)
    },
  }
}

async function runLiveStream(live: ViewMessage, task: (ctrl: AbortController) => Promise<void>) {
  streaming.value = true
  nowTick.value = Date.now()
  clearInterval(tickTimer)
  tickTimer = window.setInterval(() => (nowTick.value = Date.now()), 100)
  controller = new AbortController()
  try {
    await task(controller)
  } catch (e) {
    if (controller?.signal.aborted) {
      live.status = 'STOPPED'
    } else {
      live.status = 'FAILED'
      MessagePlugin.error((e as Error).message)
    }
  } finally {
    clearInterval(tickTimer)
    if (live.status === 'GENERATING') live.status = 'STOPPED'
    if (live.thinkingStartedAt && live.reasoningMs == null) {
      live.reasoningMs = Date.now() - live.thinkingStartedAt
    }
    clockNow.value = Date.now()
    streaming.value = false
    controller = null
    sessions.refresh().catch(() => {})
  }
}

async function send() {
  const q = question.value.trim()
  if (!q || streaming.value) return
  if (maxLen.value && q.length > maxLen.value) {
    MessagePlugin.warning(`问题不能超过 ${maxLen.value} 个字`)
    return
  }
  if (!sessionId.value) {
    const s = await sessionApi.create(kbId)
    sessionId.value = s.id
    sessions.add(s)
    router.replace({ name: 'chat', params: { kbId, sessionId: s.id } })
  }
  question.value = ''
  uploads.value = uploads.value.filter((u) => u.status !== 'READY' && u.status !== 'FAILED')

  const now = new Date().toISOString()
  const stamp = Date.now()
  const user: ViewMessage = { key: `u${stamp}`, role: 'USER', content: q, status: 'DONE', sources: [], at: now }
  const firstVer: ViewMessage = {
    key: `a${stamp}`,
    role: 'ASSISTANT',
    content: '',
    reasoning: '',
    thinkingOpen: false,
    thinkingUserToggled: false,
    status: 'GENERATING',
    mode: mode.value,
    sources: [],
    at: now,
  }
  const slot: ViewMessage = {
    ...firstVer,
    key: `slot-${stamp}`,
    versions: [firstVer],
    versionIndex: 0,
  }
  // 记录输入框当前位置，界面切换后从原位置平滑移动到底部
  const fromTop = isEmpty.value ? composerEl.value?.getBoundingClientRect().top : undefined
  messages.value.push(user, slot)
  if (fromTop != null) slideComposer(fromTop)
  const reactiveUser = messages.value[messages.value.length - 2]
  const reactiveSlot = messages.value[messages.value.length - 1]
  const live = reactiveSlot.versions![0]
  selectedKey.value = live.key
  expandedRef.value = null
  scrollToBottom(true)

  const sid = sessionId.value
  await runLiveStream(live, (ctrl) =>
    streamChat(
      sid,
      {
        question: q,
        mode: mode.value,
        modelId: models.selectedOption?.configId ?? null,
        modelName: models.selectedOption?.model ?? null,
        thinkingEffort: models.currentEffort,
      },
      buildStreamHandlers(live, { user: reactiveUser, slot: reactiveSlot, followScroll: true }),
      ctrl,
    ),
  )
}

function stop() {
  controller?.abort()
}

const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches

function slideComposer(fromTop: number) {
  if (reduceMotion) return
  nextTick(() => {
    const el = composerEl.value
    if (!el) return
    const dy = fromTop - el.getBoundingClientRect().top
    if (Math.abs(dy) < 4) return
    el.animate([{ transform: `translateY(${dy}px)` }, { transform: 'none' }], {
      duration: 460,
      easing: 'cubic-bezier(0.22, 1, 0.36, 1)',
    })
  })
}

function onKeydown(_value: unknown, { e }: { e: KeyboardEvent }) {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    send()
  }
}

function focusInput() {
  nextTick(() => textarea.value?.focus())
}

const modeOptions = computed(() =>
  MODES.map((m) => ({
    value: m.value,
    content: () =>
      h('div', { class: 'opt' }, [
        h(CheckIcon, { class: ['opt-check', { hidden: m.value !== mode.value }] }),
        h('div', { class: 'opt-body' }, [h('div', { class: 'opt-name' }, m.label), h('div', { class: 'opt-meta' }, m.desc)]),
      ]),
  })),
)

// ---------- 思考过程展示（参考 Claude / Codex） ----------

function isMsgThinking(m: ViewMessage) {
  return m.status === 'GENERATING' && !!m.reasoning && !m.content
}

function thinkingSeconds(m: ViewMessage) {
  if (m.reasoningMs != null) return (m.reasoningMs / 1000).toFixed(1)
  if (m.thinkingStartedAt) return Math.max(0.1, (nowTick.value - m.thinkingStartedAt) / 1000).toFixed(1)
  return null
}

function thinkingHeaderText(m: ViewMessage) {
  const sec = thinkingSeconds(m)
  if (isMsgThinking(m)) return sec ? `正在思考 · ${sec} 秒` : '正在思考…'
  const base = sec ? `已思考 ${sec} 秒` : '思考过程'
  if (ui.showMeta && m.status !== 'GENERATING' && m.latencyMs != null) {
    return `${base} · 用时 ${formatDuration(m.latencyMs)}`
  }
  return base
}

function toggleThinking(m: ViewMessage) {
  m.thinkingUserToggled = true
  m.thinkingOpen = !m.thinkingOpen
}

// ---------- 顶栏：对话标题与更多操作 ----------

const sessionTitle = computed(() => sessions.findById(sessionId.value)?.title)

const moreOptions = computed(() => [
  { content: '文档管理', value: 'docs' },
  ...(sessionId.value
    ? [
        { content: '重命名对话', value: 'rename' },
        { content: '删除对话', value: 'remove', theme: 'error' as const },
      ]
    : []),
])

const renaming = ref({ visible: false, title: '', saving: false })

async function onMore(d: { value?: string | number }) {
  if (d.value === 'docs') router.push({ name: 'documents', params: { kbId } })
  else if (d.value === 'rename') renaming.value = { visible: true, title: sessionTitle.value ?? '', saving: false }
  else if (d.value === 'remove' && sessionId.value) {
    const id = sessionId.value
    const ok = await confirm({
      header: '删除对话',
      body: `将删除“${sessionTitle.value ?? '当前对话'}”及其全部消息，无法恢复。`,
      confirmText: '删除',
      danger: true,
    })
    if (!ok) return
    await sessions.remove(id)
    router.replace({ name: 'chat', params: { kbId } })
  }
}

async function saveRename() {
  const title = renaming.value.title.trim()
  if (!title || !sessionId.value) return
  renaming.value.saving = true
  try {
    await sessions.rename(sessionId.value, title.slice(0, 100))
    renaming.value.visible = false
  } finally {
    renaming.value.saving = false
  }
}

// ---------- 时间分隔线 ----------

const WEEK = '日一二三四五六'

function formatDay(iso?: string) {
  if (!iso) return ''
  const d = new Date(iso)
  const pad = (n: number) => String(n).padStart(2, '0')
  const year = d.getFullYear() === new Date().getFullYear() ? '' : `${d.getFullYear()}年`
  return `${year}${d.getMonth() + 1}月${d.getDate()}日周${WEEK[d.getDay()]} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** 对话开头，以及与上一条消息间隔超过 30 分钟时显示时间 */
function showTime(i: number) {
  const cur = messages.value[i]
  if (!cur?.at || cur.role !== 'USER') return false
  const prev = messages.value.slice(0, i).reverse().find((m) => m.at)
  return !prev || Date.parse(cur.at) - Date.parse(prev.at!) > 30 * 60_000
}

// ---------- 原地重新回答 & 多版本切换（参考 ChatGPT） ----------

async function regenerate(slot: ViewMessage) {
  if (streaming.value || !sessionId.value) return
  const cur = activeReply(slot)
  const slotIdx = messages.value.findIndex((x) => x.key === slot.key)
  const prevUser = messages.value
    .slice(0, slotIdx >= 0 ? slotIdx : messages.value.length)
    .reverse()
    .find((x) => x.role === 'USER')
  const targetId = cur.id ?? slot.parentId ?? prevUser?.id
  if (!targetId) return

  if (!slot.versions) {
    slot.versions = [{ ...cur }]
    slot.versionIndex = 0
  }
  const hadSelected =
    selectedKey.value === slot.key || slot.versions.some((v) => v.key === selectedKey.value)

  const newVer: ViewMessage = {
    key: `a${Date.now()}`,
    parentId: slot.parentId ?? prevUser?.id,
    role: 'ASSISTANT',
    content: '',
    reasoning: '',
    thinkingOpen: false,
    thinkingUserToggled: false,
    status: 'GENERATING',
    mode: mode.value,
    sources: [],
    at: new Date().toISOString(),
  }
  slot.versions.push(newVer)
  slot.versionIndex = slot.versions.length - 1
  const live = slot.versions[slot.versionIndex]
  if (hadSelected) {
    selectedKey.value = live.key
    expandedRef.value = null
  }
  const isLastSlot = slotIdx === messages.value.length - 1
  if (isLastSlot) scrollToBottom(true)

  const sid = sessionId.value
  await runLiveStream(live, (ctrl) =>
    streamRegenerate(
      sid,
      targetId,
      {
        mode: mode.value,
        modelId: models.selectedOption?.configId ?? null,
        modelName: models.selectedOption?.model ?? null,
        thinkingEffort: models.currentEffort,
      },
      buildStreamHandlers(live, { slot, followScroll: isLastSlot }),
      ctrl,
    ),
  )
}

function switchVersion(slot: ViewMessage, delta: number) {
  if (streaming.value || !slot.versions || slot.versions.length <= 1) return
  const next = (slot.versionIndex ?? 0) + delta
  if (next < 0 || next >= slot.versions.length) return
  const hadSelected =
    selectedKey.value === slot.key || slot.versions.some((v) => v.key === selectedKey.value)
  slot.versionIndex = next
  const cur = slot.versions[next]
  if (hadSelected) {
    selectedKey.value = cur.key
    expandedRef.value = null
  }
  if (sessionId.value && cur.id) {
    sessionApi.activateMessage(sessionId.value, cur.id).catch(() => {})
  }
}

// ---------- 滚动 ----------

function onScroll() {
  const el = scroller.value
  if (el) atBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 48
}

/** 默认只在用户停留在底部时跟随新内容；force 用于发送问题、切换对话。 */
function scrollToBottom(force = false, smooth = false) {
  if (!force && !atBottom.value) return
  nextTick(() => {
    const el = scroller.value
    if (el) el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
    atBottom.value = true
  })
}

// ---------- 复制 ----------

const copiedKey = ref<string>()

async function copy(m: ViewMessage) {
  try {
    await navigator.clipboard.writeText(m.content)
    copiedKey.value = m.key
    setTimeout(() => copiedKey.value === m.key && (copiedKey.value = undefined), 1500)
  } catch {
    MessagePlugin.error('复制失败，请手动选择文字复制')
  }
}

// ---------- 资料来源面板 ----------

const panelOpen = ref(false)
const expandedRef = ref<number | null>(null)
const chunkCache = reactive(new Map<number, { loading: boolean; data?: ChunkDetail; missing?: boolean }>())
const panelSources = computed(() => selected.value?.sources ?? [])
const citedCount = (m: ViewMessage) => m.sources.filter((s) => s.cited).length

function openSources(m: ViewMessage, refNo?: number) {
  selectedKey.value = m.key
  panelOpen.value = true
  expandedRef.value = null
  const item = refNo != null ? m.sources.find((s) => s.refNo === refNo) : undefined
  if (item) expand(item, true)
}

async function expand(s: SourceItem, force = false) {
  if (!force && expandedRef.value === s.refNo) {
    expandedRef.value = null
    return
  }
  expandedRef.value = s.refNo
  nextTick(() => document.getElementById(`src-${s.refNo}`)?.scrollIntoView({ block: 'nearest', behavior: 'smooth' }))
  if (!s.chunkId || chunkCache.has(s.chunkId)) return
  const id = s.chunkId
  chunkCache.set(id, { loading: true })
  try {
    chunkCache.set(id, { loading: false, data: await docApi.chunk(id) })
  } catch {
    chunkCache.set(id, { loading: false, missing: true })
  }
}

/** 点击回答中的引用编号 [n]：打开来源面板并展开对应片段 */
function onAnswerClick(m: ViewMessage, e: MouseEvent) {
  const target = e.target as HTMLElement
  if (target.classList.contains('cite')) openSources(m, Number(target.dataset.ref))
}

// ---------- 在对话中上传文档 ----------

const fileInput = ref<HTMLInputElement>()
const uploads = ref<UploadItem[]>([])
let pollTimer: number | undefined
const indexing = computed(() => uploads.value.some((u) => u.status !== 'READY' && u.status !== 'FAILED'))

async function onPickFiles(e: Event) {
  const input = e.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  const ok = files.filter((f) => isAccepted(f.name))
  const rejected = files.filter((f) => !ok.includes(f))
  if (rejected.length) MessagePlugin.warning(`不支持的文件类型：${rejected.map((f) => f.name).join('、')}`)
  if (!ok.length) return

  const items = ok.map((f, i) => ({ key: `${Date.now()}-${i}`, name: f.name, status: 'UPLOADING' as const }))
  uploads.value.push(...items)
  const keys = new Set(items.map((i) => i.key))
  try {
    const results = await docApi.upload(kbId, ok)
    for (const r of results) {
      const it = uploads.value.find((u) => keys.has(u.key) && u.name === r.fileName && u.status === 'UPLOADING')
      if (!it) continue
      if (r.success) {
        it.docId = r.docId
        it.status = 'PENDING'
      } else {
        it.status = 'FAILED'
        it.error = r.message
      }
    }
  } catch {
    uploads.value.filter((u) => keys.has(u.key) && u.status === 'UPLOADING').forEach((u) => (u.status = 'FAILED'))
  }
  poll()
}

async function poll() {
  clearTimeout(pollTimer)
  const pending = uploads.value.filter((u) => u.docId && (u.status === 'PENDING' || u.status === 'PROCESSING'))
  if (!pending.length) return
  let changed = false
  try {
    const docs = await docApi.list(kbId)
    for (const u of pending) {
      const d = docs.find((x) => x.id === u.docId)
      if (d && d.status !== u.status) {
        u.status = d.status
        u.error = d.errorMsg
        changed = true
      }
    }
    if (changed) await Promise.all([loadKb(), loadDocs()])
  } finally {
    if (uploads.value.some((u) => u.status === 'PENDING' || u.status === 'PROCESSING')) {
      pollTimer = window.setTimeout(poll, 2000)
    }
  }
}

function uploadText(u: UploadItem) {
  return { UPLOADING: '上传中', PENDING: '排队中', PROCESSING: '建立索引中', READY: '可检索', FAILED: '失败' }[u.status]
}

// ---------- 空对话时的建议：根据知识库的文档情况 ----------

const docs = ref<Doc[]>([])
let statePoll: number | undefined

async function loadDocs() {
  docs.value = await docApi.list(kbId)
}

/** empty：没有文档；indexing：有文档正在建立索引；failed：文档都处理失败；ready：可以提问 */
const kbState = computed<'empty' | 'indexing' | 'failed' | 'ready'>(() => {
  const ready = docs.value.filter((d) => d.status === 'READY').length
  if (ready > 0) return 'ready'
  if (!docs.value.length && !uploads.value.length) return 'empty'
  const busy = docs.value.some((d) => d.status === 'PENDING' || d.status === 'PROCESSING') || indexing.value
  return busy ? 'indexing' : docs.value.length ? 'failed' : 'empty'
})

const readyDocs = computed(() => docs.value.filter((d) => d.status === 'READY'))

/** 以最近上传的文档为题，生成几条可以直接点击的问题 */
const prompts = computed(() => {
  const names = readyDocs.value.map((d) => d.fileName.replace(/\.[^.]+$/, '')).slice(0, 3)
  const templates = [
    (n: string) => ({ title: `《${n}》主要讲了什么？`, sub: '概括要点' }),
    (n: string) => ({ title: `总结一下《${n}》的重点`, sub: '复习提纲' }),
    (n: string) => ({ title: `《${n}》中有哪些关键概念？`, sub: '梳理概念' }),
  ]
  return names.map((n, i) => templates[i](n))
})

function ask(text: string) {
  question.value = text
  send()
}

// 文档建立索引期间定时刷新，完成后建议自动切换为可提问的状态
function scheduleStatePoll() {
  clearTimeout(statePoll)
  if (kbState.value !== 'indexing') return
  statePoll = window.setTimeout(async () => {
    await Promise.all([loadDocs(), loadKb()]).catch(() => {})
    scheduleStatePoll()
  }, 2500)
}
watch(kbState, scheduleStatePoll)

// ---------- 生命周期 ----------

onMounted(async () => {
  clockTimer = window.setInterval(() => (clockNow.value = Date.now()), 30_000)
  system.load().catch(() => {})
  if (!(await loadKb())) {
    MessagePlugin.error('知识库不存在')
    ws.setCurrent(null)
    router.replace({ name: 'home' })
    return
  }
  ws.setCurrent({ id: kb.value!.id, name: kb.value!.name })
  await Promise.all([loadMessages(), loadDocs().catch(() => {})])
  focusInput()
})

onBeforeUnmount(() => {
  stop()
  clearInterval(tickTimer)
  clearInterval(clockTimer)
  clearTimeout(pollTimer)
  clearTimeout(statePoll)
})
</script>

<template>
  <div class="chat">
    <section class="conv" :class="{ empty: isEmpty }">
      <TopBar>
        <KbPicker :kb-id="kbId" :name="kb?.name" />
        <Transition name="fade">
          <span v-if="sessionTitle && !ui.narrow" :key="sessionTitle" class="conv-title" :title="sessionTitle">
            {{ sessionTitle }}
          </span>
        </Transition>
        <template #right>
          <t-tooltip v-if="ui.narrow" content="新对话">
            <t-button variant="text" shape="square" @click="router.push({ name: 'chat', params: { kbId } })">
              <EditIcon />
            </t-button>
          </t-tooltip>
          <t-dropdown :options="moreOptions" trigger="click" placement="bottom-right" @click="onMore">
            <t-button variant="text" shape="square"><MoreIcon /></t-button>
          </t-dropdown>
        </template>
      </TopBar>

      <!-- 对话内容 -->
      <div v-if="!isEmpty" ref="scroller" class="scroller" @scroll="onScroll">
        <div class="thread">
          <div v-if="loadingMessages" class="msg-skeleton">
            <div class="sk-user"><t-skeleton animation="gradient" :row-col="[{ width: '220px', height: '40px' }]" /></div>
            <t-skeleton
              animation="gradient"
              :row-col="[{ width: '92%' }, { width: '100%' }, { width: '78%' }, { width: '60%' }]"
            />
          </div>
          <template v-for="(m, i) in messages" :key="m.key">
          <div v-if="showTime(i)" class="time-divider">{{ formatDay(m.at) }}</div>
          <div class="msg" :class="m.role === 'USER' ? 'msg-user' : 'msg-ai'">
            <div v-if="m.role === 'USER'" class="user-bubble">{{ m.content }}</div>
            <template v-else>
              <Transition name="ver-fade" mode="out-in">
                <div :key="activeReply(m).key" class="ai-ver-body">
                  <!-- 顶部：无思考过程时展示回答耗时（有思考过程时已并入思考折叠标题） -->
                  <div
                    v-if="!activeReply(m).reasoning && activeReply(m).status !== 'GENERATING' && activeReply(m).latencyMs != null && ui.showMeta"
                    class="reply-duration"
                  >
                    用时 {{ formatDuration(activeReply(m).latencyMs!) }}
                  </div>
                  <div v-if="activeReply(m).rewrittenQuery" class="rewritten">
                    <SearchIcon />已按“{{ activeReply(m).rewrittenQuery }}”检索资料
                  </div>
                  <!-- 思考过程（参考 Claude / Codex：思考时平滑展开流式滚动，出正文后自动折叠并展示总耗时） -->
                  <div
                    v-if="activeReply(m).reasoning"
                    class="think-block"
                    :class="{ live: isMsgThinking(activeReply(m)), open: activeReply(m).thinkingOpen }"
                  >
                    <button type="button" class="think-toggle" @click="toggleThinking(activeReply(m))">
                      <span v-if="isMsgThinking(activeReply(m))" class="think-dot" />
                      <LightbulbIcon v-else class="think-icon" />
                      <span :class="{ 'shimmer-text': isMsgThinking(activeReply(m)) }">{{ thinkingHeaderText(activeReply(m)) }}</span>
                      <ChevronRightIcon class="think-chevron" :class="{ open: activeReply(m).thinkingOpen }" />
                    </button>
                    <div class="think-collapse" :class="{ open: activeReply(m).thinkingOpen }">
                      <div class="think-collapse-inner">
                        <div
                          :id="`think-${activeReply(m).key}`"
                          class="think-body"
                          :class="{ live: isMsgThinking(activeReply(m)) }"
                        >
                          {{ activeReply(m).reasoning }}
                        </div>
                      </div>
                    </div>
                  </div>
                  <div
                    v-if="activeReply(m).content"
                    class="markdown answer"
                    :class="{ streaming: activeReply(m).status === 'GENERATING' }"
                    @click="onAnswerClick(activeReply(m), $event)"
                    v-html="renderAnswer(activeReply(m).content, activeReply(m).sources.map((s) => s.refNo))"
                  />
                  <div v-else-if="activeReply(m).status === 'GENERATING' && !activeReply(m).reasoning" class="thinking">
                    <span class="pulse" /><span class="shimmer-text">{{ activeReply(m).mode === 'none' ? '正在生成回答…' : '正在检索资料…' }}</span>
                  </div>
                </div>
              </Transition>

              <div v-if="activeReply(m).status !== 'GENERATING'" class="actions">
                <t-tooltip :content="copiedKey === activeReply(m).key ? '已复制' : '复制'">
                  <t-button variant="text" shape="square" size="small" @click="copy(activeReply(m))">
                    <CheckIcon v-if="copiedKey === activeReply(m).key" /><CopyIcon v-else />
                  </t-button>
                </t-tooltip>
                <t-tooltip v-if="!streaming" content="重新回答">
                  <t-button variant="text" shape="square" size="small" @click="regenerate(m)">
                    <RefreshIcon />
                  </t-button>
                </t-tooltip>
                <!-- ChatGPT 风格多版本回答切换器 -->
                <span v-if="(m.versions?.length ?? 1) > 1" class="ver-pager">
                  <button
                    type="button"
                    class="ver-btn"
                    title="上一版本"
                    :disabled="streaming || (m.versionIndex ?? 0) <= 0"
                    @click="switchVersion(m, -1)"
                  >
                    <ChevronLeftIcon />
                  </button>
                  <span class="ver-count">{{ (m.versionIndex ?? 0) + 1 }} / {{ m.versions!.length }}</span>
                  <button
                    type="button"
                    class="ver-btn"
                    title="下一版本"
                    :disabled="streaming || (m.versionIndex ?? 0) >= m.versions!.length - 1"
                    @click="switchVersion(m, 1)"
                  >
                    <ChevronRightIcon />
                  </button>
                </span>
                <t-button
                  v-if="activeReply(m).sources.length"
                  variant="text"
                  size="small"
                  class="src-btn"
                  :class="{ on: panelOpen && selectedKey === activeReply(m).key }"
                  @click="openSources(activeReply(m))"
                >
                  <template #icon><FileIcon /></template>
                  资料来源<template v-if="citedCount(activeReply(m))"> · 引用 {{ citedCount(activeReply(m)) }} 处</template>
                </t-button>
                <t-tag
                  v-if="STATUS_TEXT[activeReply(m).status]"
                  size="small"
                  variant="light"
                  :theme="activeReply(m).status === 'FAILED' ? 'danger' : activeReply(m).status === 'NO_EVIDENCE' ? 'warning' : 'default'"
                >
                  {{ STATUS_TEXT[activeReply(m).status] }}
                </t-tag>
                <span v-if="activeReply(m).mode && activeReply(m).mode !== 'vector'" class="meta">
                  {{ MODES.find((x) => x.value === activeReply(m).mode)?.label }}
                </span>
                <span v-if="ui.showMeta && activeReply(m).model" class="meta">{{ activeReply(m).model }}</span>
                <span
                  v-if="activeReply(m).at"
                  class="meta msg-time"
                  :title="formatTime(activeReply(m).at!)"
                >
                  {{ formatRelativeTime(activeReply(m).at, clockNow) }}
                </span>
              </div>
            </template>
          </div>
          </template>
        </div>
      </div>

      <!-- 空对话：问候语 + 根据文档情况给出建议 + 居中的输入框 -->
      <div v-else class="greeting">
        <h1 class="anim-rise">{{ displayName ? `${displayName}，` : '' }}想问点什么？</h1>
        <p v-if="kb" class="anim-rise" style="animation-delay: 60ms">
          <template v-if="kbState === 'ready'">
            回答只依据「{{ kb.name }}」中的 {{ readyDocs.length }} 份文档，并在结论后标注出处
          </template>
          <template v-else>「{{ kb.name }}」需要先放入笔记，才能基于它回答问题</template>
        </p>

        <div v-if="kbState === 'empty'" class="suggest anim-rise" style="animation-delay: 120ms">
          <div class="suggest-icon"><UploadIcon /></div>
          <div class="suggest-body">
            <div class="suggest-title">这个知识库还是空的</div>
            <div class="suggest-desc">把笔记放进来就可以提问了，支持 {{ ACCEPT_TEXT }}</div>
          </div>
          <div class="suggest-ops">
            <t-button shape="round" @click="fileInput?.click()">上传笔记</t-button>
            <t-button variant="text" @click="router.push({ name: 'documents', params: { kbId } })">文档管理</t-button>
          </div>
        </div>

        <div v-else-if="kbState === 'indexing'" class="suggest anim-rise" style="animation-delay: 120ms">
          <div class="suggest-icon spin"><LoadingIcon /></div>
          <div class="suggest-body">
            <div class="suggest-title">正在建立索引</div>
            <div class="suggest-desc">文档切分和向量化通常只需几秒，完成后这里会给出可以直接提问的问题</div>
          </div>
        </div>

        <div v-else-if="kbState === 'failed'" class="suggest warn anim-rise" style="animation-delay: 120ms">
          <div class="suggest-icon"><ErrorCircleFilledIcon /></div>
          <div class="suggest-body">
            <div class="suggest-title">文档没有处理成功</div>
            <div class="suggest-desc">可以在文档管理中查看失败原因，重建索引或换一份文件上传</div>
          </div>
          <div class="suggest-ops">
            <t-button shape="round" variant="outline" @click="router.push({ name: 'documents', params: { kbId } })">
              查看原因
            </t-button>
          </div>
        </div>

        <template v-else>
          <div class="prompts">
            <button
              v-for="(p, i) in prompts"
              :key="p.title"
              type="button"
              class="prompt anim-rise"
              :style="{ animationDelay: `${120 + i * 60}ms` }"
              @click="ask(p.title)"
            >
              <span class="prompt-title">{{ p.title }}</span>
              <span class="prompt-sub">{{ p.sub }}</span>
            </button>
          </div>
          <p v-if="readyDocs.length < 3" class="few anim-rise" style="animation-delay: 300ms">
            目前只有 {{ readyDocs.length }} 份文档，<t-link theme="primary" @click="fileInput?.click()">补充更多笔记</t-link>能让回答更全面
          </p>
        </template>
      </div>

      <!-- 输入区 -->
      <div class="composer-area">
        <div class="composer-inner">
          <Transition name="pop">
            <t-button
              v-if="!isEmpty && !atBottom"
              class="to-bottom"
              shape="circle"
              variant="outline"
              @click="scrollToBottom(true, true)"
            >
              <ArrowDownIcon />
            </t-button>
          </Transition>

          <p v-if="!isEmpty" class="disclaimer">回答依据知识库资料生成，可能有误，请核对出处</p>

          <div ref="composerEl" class="composer">
            <TransitionGroup v-if="uploads.length" name="att" tag="div" class="attachments">
              <div v-for="(u, i) in uploads" :key="u.key" class="attachment" :class="u.status.toLowerCase()">
                <t-tooltip :content="u.error || uploadText(u)" :disabled="!u.error">
                  <span class="att-icon">
                    <CheckCircleFilledIcon v-if="u.status === 'READY'" />
                    <ErrorCircleFilledIcon v-else-if="u.status === 'FAILED'" />
                    <LoadingIcon v-else />
                  </span>
                </t-tooltip>
                <span class="att-body">
                  <span class="att-name" :title="u.name">{{ u.name }}</span>
                  <span class="att-status">{{ uploadText(u) }}</span>
                </span>
                <t-button size="small" variant="text" shape="square" @click="uploads.splice(i, 1)"><CloseIcon /></t-button>
              </div>
            </TransitionGroup>

            <t-textarea
              ref="textarea"
              v-model="question"
              class="input"
              :autosize="{ minRows: 2, maxRows: 8 }"
              :maxlength="maxLen || undefined"
              :placeholder="kb ? `询问「${kb.name}」` : '有问题，尽管问'"
              @keydown="onKeydown"
            />

            <div class="composer-bar">
              <!-- 左侧：上传文档 + 检索模式 -->
              <div class="bar-left">
                <t-tooltip content="上传笔记到当前知识库">
                  <button type="button" class="plus-btn" aria-label="上传笔记到当前知识库" @click="fileInput?.click()">
                    <AddIcon />
                  </button>
                </t-tooltip>
                <input ref="fileInput" type="file" multiple :accept="ACCEPT.join(',')" hidden @change="onPickFiles" />

                <t-dropdown
                  :options="modeOptions"
                  trigger="click"
                  placement="top-left"
                  :min-column-width="220"
                  :max-column-width="280"
                  :disabled="streaming"
                  @click="(d: { value?: string | number }) => (mode = String(d.value))"
                >
                  <button
                    type="button"
                    class="pill-btn"
                    :class="{ active: mode !== 'none' }"
                    :disabled="streaming"
                  >
                    <SearchIcon />
                    <span class="pill-text">{{ modeLabel }}</span>
                    <ChevronDownIcon class="pill-chevron" />
                  </button>
                </t-dropdown>
              </div>

              <!-- 右侧：统一模型与思考强度选择器 + 发送 -->
              <div class="bar-right">
                <span v-if="maxLen && question.length > maxLen * 0.8" class="count">{{ question.length }}/{{ maxLen }}</span>

                <ModelPicker :disabled="streaming" />

                <Transition name="pop" mode="out-in">
                  <button
                    v-if="streaming"
                    key="stop"
                    type="button"
                    class="send-btn is-stop"
                    title="停止生成"
                    aria-label="停止生成"
                    @click="stop"
                  >
                    <svg viewBox="0 0 24 24" width="14" height="14" fill="currentColor" aria-hidden="true">
                      <rect x="4.5" y="4.5" width="15" height="15" rx="3.2" />
                    </svg>
                  </button>
                  <button
                    v-else
                    key="send"
                    type="button"
                    class="send-btn"
                    title="发送（Enter），换行用 Shift + Enter"
                    aria-label="发送"
                    :disabled="!question.trim()"
                    @click="send"
                  >
                    <svg
                      viewBox="0 0 24 24"
                      width="17"
                      height="17"
                      fill="none"
                      stroke="currentColor"
                      stroke-width="2.4"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                      aria-hidden="true"
                    >
                      <path d="M12 19V5" />
                      <path d="M6.5 10.5L12 5l5.5 5.5" />
                    </svg>
                  </button>
                </Transition>
              </div>
            </div>
          </div>
          <p v-if="indexing" class="disclaimer below">文档建立索引后才能被检索</p>
        </div>
      </div>
    </section>

    <!-- 资料来源面板 -->
    <Transition :name="ui.narrow ? 'sheet' : 'panel'">
    <aside v-if="panelOpen" class="sources" :class="{ overlay: ui.narrow }">
      <div class="sources-inner">
      <div class="src-head">
        <div>
          <div class="src-title">资料来源</div>
          <div class="src-sub">
            检索到 {{ panelSources.length }} 个片段<template v-if="selected && citedCount(selected)">，回答引用了 {{ citedCount(selected) }} 个</template>
          </div>
        </div>
        <t-button variant="text" shape="square" @click="panelOpen = false"><CloseIcon /></t-button>
      </div>
      <div class="src-list">
        <div
          v-for="s in panelSources"
          :id="`src-${s.refNo}`"
          :key="s.refNo"
          class="src-item"
          :class="{ cited: s.cited, open: expandedRef === s.refNo }"
          @click="expand(s)"
        >
          <div class="src-item-head">
            <span class="cite">{{ s.refNo }}</span>
            <span class="src-doc" :title="s.docName">{{ s.docName }}</span>
            <t-tag v-if="s.cited" size="small" theme="success" variant="light">已引用</t-tag>
          </div>
          <div class="src-meta">
            第 {{ s.chunkIndex + 1 }} 块<template v-if="s.score != null"> · 相关度 {{ s.score.toFixed(2) }}</template>
            <template v-if="s.headingPath"> · {{ s.headingPath }}</template>
          </div>
          <template v-if="expandedRef === s.refNo">
            <div v-if="!s.chunkId || chunkCache.get(s.chunkId)?.missing" class="src-missing">该来源所在的文档已被删除</div>
            <div v-else-if="chunkCache.get(s.chunkId)?.loading" class="src-loading">
              <t-skeleton animation="gradient" :row-col="[{ width: '100%' }, { width: '92%' }, { width: '70%' }]" />
            </div>
            <pre v-else class="src-full" @click.stop>{{ chunkCache.get(s.chunkId)?.data?.content }}</pre>
          </template>
          <div v-else-if="s.snippet" class="src-snippet">{{ s.snippet }}</div>
        </div>
      </div>
      </div>
    </aside>
    </Transition>

    <t-dialog
      v-model:visible="renaming.visible"
      header="重命名对话"
      width="min(420px, 92vw)"
      :confirm-btn="{ content: '保存', loading: renaming.saving }"
      @confirm="saveRename"
    >
      <t-input v-model="renaming.title" :maxlength="100" autofocus @enter="saveRename" />
    </t-dialog>
  </div>
</template>

<style scoped>
.chat {
  display: flex;
  height: 100%;
  background: var(--td-bg-color-container);
}

/* ---------- 对话区 ---------- */
.conv {
  position: relative;
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.scroller {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.thread {
  max-width: 768px;
  margin: 0 auto;
  padding: 16px 24px 40px;
}

.msg-skeleton {
  display: flex;
  flex-direction: column;
  gap: 20px;
  padding-top: 8px;
}

.sk-user {
  display: flex;
  justify-content: flex-end;
}

.msg {
  margin-bottom: 28px;
  animation: msg-in var(--dur-slow) var(--ease-out) both;
}

@keyframes msg-in {
  from {
    opacity: 0;
    transform: translateY(12px);
  }
}

.msg-user .user-bubble {
  transform-origin: right bottom;
  animation: bubble-in var(--dur) var(--ease-out) both;
}

@keyframes bubble-in {
  from {
    opacity: 0;
    transform: scale(0.92) translateY(6px);
  }
}


.msg-user {
  display: flex;
  justify-content: flex-end;
}

.user-bubble {
  max-width: 75%;
  padding: 10px 18px;
  border-radius: 22px;
  background: var(--chat-user-bubble);
  color: var(--td-text-color-primary);
  font: var(--td-font-body-large);
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.reply-duration {
  margin-bottom: 8px;
  font: var(--td-font-body-small);
  font-variant-numeric: tabular-nums;
  color: var(--td-text-color-placeholder);
}

.rewritten {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

/* ---------- 思考过程（参考 Claude / Codex） ---------- */
.think-block {
  margin-bottom: 12px;
}

.think-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 10px 0 8px;
  margin-left: -8px;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font: var(--td-font-body-small);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: background var(--dur-fast), color var(--dur-fast);
}

.think-toggle:hover {
  background: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.think-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--td-brand-color);
  animation: pulse 1.2s ease-in-out infinite;
}

.think-icon {
  font-size: 14px;
  color: var(--td-text-color-placeholder);
}

.think-chevron {
  font-size: 14px;
  color: var(--td-text-color-placeholder);
  transition: transform var(--dur-fast) var(--ease-out);
}

.think-chevron.open {
  transform: rotate(90deg);
}

.think-collapse {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition:
    grid-template-rows var(--dur) var(--ease-out),
    opacity var(--dur-fast) var(--ease-out);
}

.think-collapse.open {
  grid-template-rows: 1fr;
  opacity: 1;
}

.think-collapse-inner {
  overflow: hidden;
}

.think-body {
  margin: 4px 0 4px 6px;
  padding: 4px 4px 4px 14px;
  max-height: 420px;
  overflow-y: auto;
  border-left: 2px solid var(--td-component-stroke);
  color: var(--td-text-color-secondary);
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.think-body.live {
  max-height: 180px;
  mask-image: linear-gradient(to bottom, transparent 0%, #000 18px, #000 100%);
  -webkit-mask-image: linear-gradient(to bottom, transparent 0%, #000 18px, #000 100%);
}

.answer {
  font: var(--td-font-body-large);
  line-height: 1.75;
  color: var(--td-text-color-primary);
}

/* 回答排版：段落、列表之间留出更多空间，接近 ChatGPT 的阅读节奏 */
.answer :deep(p) {
  margin: 0 0 14px;
}

.answer :deep(p:last-child) {
  margin-bottom: 0;
}

.answer :deep(ul),
.answer :deep(ol) {
  margin: 4px 0 14px;
  padding-left: 24px;
}

.answer :deep(li) {
  margin: 4px 0;
}

.answer :deep(strong) {
  font-weight: 600;
}

.answer :deep(h1),
.answer :deep(h2),
.answer :deep(h3),
.answer :deep(h4) {
  margin: 20px 0 10px;
  font-weight: 600;
  line-height: 1.4;
}

.answer :deep(h1) { font-size: 20px; }
.answer :deep(h2) { font-size: 18px; }
.answer :deep(h3),
.answer :deep(h4) { font-size: 16px; }

.answer :deep(table) {
  margin: 8px 0 14px;
  font-size: 14px;
}

/* 时间分隔线 */
.time-divider {
  margin: 4px 0 20px;
  text-align: center;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

/* 顶栏中的对话标题 */
.conv-title {
  min-width: 0;
  margin-left: 4px;
  padding-left: 12px;
  border-left: 1px solid var(--td-component-stroke);
  font: var(--td-font-body-medium);
  color: var(--td-text-color-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.thinking {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  color: var(--td-text-color-secondary);
}

.pulse {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--td-text-color-primary);
  animation: pulse 1.2s ease-in-out infinite;
}

@keyframes pulse {
  50% {
    transform: scale(0.6);
    opacity: 0.4;
  }
}

.actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin-top: 10px;
  margin-left: -6px;
  color: var(--td-text-color-secondary);
  animation: fade-in var(--dur) var(--ease-out);
}

.actions :deep(.t-button--variant-text) {
  color: var(--td-text-color-secondary);
}

.actions :deep(.t-button--variant-text:hover) {
  color: var(--td-text-color-primary);
}

.src-btn {
  color: var(--td-text-color-secondary);
}

.src-btn.on {
  color: var(--td-brand-color);
  background: var(--td-brand-color-light);
}

.meta {
  margin-left: 4px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.msg-time {
  font-variant-numeric: tabular-nums;
}

/* ChatGPT 风格多版本回答切换器：< 2 / 3 > */
.ver-pager {
  display: inline-flex;
  align-items: center;
  gap: 1px;
  margin: 0 2px;
  color: var(--td-text-color-secondary);
  user-select: none;
}

.ver-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--td-text-color-secondary);
  cursor: pointer;
  transition: background var(--dur-fast), color var(--dur-fast);
}

.ver-btn:hover:not(:disabled) {
  background: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.ver-btn:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.ver-btn :deep(.t-icon) {
  font-size: 14px;
}

.ver-count {
  min-width: 30px;
  text-align: center;
  font-size: 12px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  color: var(--td-text-color-secondary);
}

.ver-fade-enter-active,
.ver-fade-leave-active {
  transition: opacity 0.18s ease, transform 0.18s var(--ease-out);
}

.ver-fade-enter-from,
.ver-fade-leave-to {
  opacity: 0;
  transform: translateY(3px);
}

/* ---------- 空对话 ---------- */
.greeting {
  max-width: 768px;
  width: 100%;
  margin: auto auto 0;
  padding: 0 24px 28px;
  text-align: center;
}

.greeting h1 {
  margin: 0 0 10px;
  font: var(--td-font-headline-small);
  font-weight: 600;
  color: var(--td-text-color-primary);
}

.greeting p {
  margin: 0;
  color: var(--td-text-color-secondary);
}

.suggest {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 24px;
  padding: 16px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 16px;
  text-align: left;
  background: var(--td-bg-color-container);
}

.suggest-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border-radius: 12px;
  background: var(--td-brand-color-light);
  color: var(--td-brand-color);
  font-size: 20px;
}

.suggest.warn .suggest-icon {
  background: var(--td-error-color-light);
  color: var(--td-error-color);
}

.suggest-icon.spin :deep(svg) {
  animation: spin 1s linear infinite;
}

.suggest-body {
  flex: 1;
  min-width: 0;
}

.suggest-title {
  font: var(--td-font-title-small);
  font-weight: 600;
}

.suggest-desc {
  margin-top: 2px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-secondary);
}

.suggest-ops {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.prompts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 10px;
  margin-top: 24px;
}

.prompt {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 16px;
  background: var(--td-bg-color-container);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s, transform 0.2s, box-shadow 0.2s;
}

.prompt:hover {
  border-color: var(--td-brand-color-focus);
  background: var(--td-bg-color-container-hover);
  transform: translateY(-2px);
  box-shadow: var(--td-shadow-1);
}

.prompt-title {
  font: var(--td-font-body-medium);
  color: var(--td-text-color-primary);
}

.prompt-sub {
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.few {
  margin-top: 14px !important;
  font: var(--td-font-body-small);
}

.conv.empty .composer-area {
  margin-bottom: auto;
}

/* ---------- 输入区 ---------- */
.composer-area {
  flex-shrink: 0;
  padding: 0 24px 16px;
}

.composer-inner {
  position: relative;
  max-width: 768px;
  margin: 0 auto;
}

.to-bottom {
  position: absolute;
  left: 50%;
  bottom: calc(100% + 12px);
  transform: translateX(-50%);
  background: var(--td-bg-color-container);
  box-shadow: var(--td-shadow-1);
}

.composer {
  position: relative;
  z-index: 1;
  padding: 12px 12px 10px 12px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 24px;
  background: var(--td-bg-color-container);
  box-shadow: var(--td-shadow-1);
  transition: border-color var(--dur-fast), box-shadow var(--dur);
}

.composer:focus-within {
  border-color: var(--td-brand-color-focus);
  box-shadow: var(--td-shadow-2);
}

.composer .input {
  width: 100%;
}

.composer-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 6px;
}

.bar-left,
.bar-right {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.plus-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: transparent;
  color: var(--td-text-color-secondary);
  cursor: pointer;
  flex-shrink: 0;
  transition: background var(--dur-fast), color var(--dur-fast), transform var(--dur-fast) var(--ease-out);
}

.plus-btn:hover {
  background: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.plus-btn:active {
  transform: scale(0.93);
}

.plus-btn :deep(.t-icon) {
  font-size: 16px;
}

.input :deep(.t-textarea__inner) {
  padding: 2px 6px;
  border: none;
  box-shadow: none;
  background: transparent;
  resize: none;
  font-size: 15px;
  line-height: 1.55;
  color: var(--td-text-color-primary);
}

.input :deep(.t-textarea__limit) {
  display: none;
}

.pill-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 11px;
  border: 1px solid transparent;
  border-radius: 999px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font-size: 13px;
  font-weight: 500;
  line-height: 1;
  cursor: pointer;
  flex-shrink: 0;
  transition:
    background var(--dur-fast),
    color var(--dur-fast),
    border-color var(--dur-fast);
}

.pill-btn:hover:not(:disabled) {
  background: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.pill-btn.active {
  border-color: color-mix(in srgb, var(--td-brand-color) 20%, transparent);
  background: color-mix(in srgb, var(--td-brand-color) 8%, transparent);
  color: var(--td-brand-color);
}

.pill-btn.active:hover:not(:disabled) {
  background: color-mix(in srgb, var(--td-brand-color) 14%, transparent);
}

.pill-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.pill-btn :deep(.t-icon) {
  font-size: 14px;
  flex-shrink: 0;
}

.pill-chevron {
  font-size: 13px !important;
  opacity: 0.7;
}

/* 发送 / 停止按钮：参考 ChatGPT 高对比圆形实心风格（粗圆角箭头 + 实心圆角方块） */
.send-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: #141414;
  color: #ffffff;
  cursor: pointer;
  flex-shrink: 0;
  transition:
    background 0.2s ease,
    color 0.2s ease,
    opacity 0.2s ease,
    transform var(--dur-fast) var(--ease-out);
}

.send-btn svg {
  display: block;
}

.send-btn:hover:not(:disabled) {
  background: #2e2e2e;
  transform: scale(1.05);
}

.send-btn:active:not(:disabled) {
  transform: scale(0.93);
}

.send-btn:disabled {
  background: #e5e5e5;
  color: #ffffff;
  cursor: not-allowed;
}

:root[theme-mode='dark'] .send-btn {
  background: #ffffff;
  color: #141414;
}

:root[theme-mode='dark'] .send-btn:hover:not(:disabled) {
  background: #e4e4e7;
}

:root[theme-mode='dark'] .send-btn:disabled {
  background: #303036;
  color: #6b6b73;
}

/* 小元素弹出 / 收起 */
.pop-enter-active,
.pop-leave-active {
  transition:
    opacity var(--dur-fast) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.pop-enter-from,
.pop-leave-to {
  opacity: 0;
  transform: scale(0.6);
}

.to-bottom.pop-enter-from,
.to-bottom.pop-leave-to {
  transform: translateX(-50%) scale(0.6);
}

/* 附件进入、离开 */
.att-enter-active,
.att-leave-active {
  transition: all var(--dur) var(--ease-out);
}

.att-enter-from,
.att-leave-to {
  opacity: 0;
  transform: translateY(6px) scale(0.96);
}

.disclaimer.below {
  margin: 8px 0 0;
}

.count {
  align-self: center;
  margin: 0 4px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.disclaimer {
  margin: 0 0 8px;
  text-align: center;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

/* 上传中的附件 */
.attachments {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 2px 0 8px;
}

.attachment {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 260px;
  padding: 6px 4px 6px 10px;
  border: 1px solid var(--td-component-stroke);
  border-radius: var(--td-radius-large);
  background: var(--td-bg-color-secondarycontainer);
}

.att-icon {
  display: inline-flex;
  font-size: 18px;
  color: var(--td-brand-color);
}

.attachment.ready .att-icon {
  color: var(--td-success-color);
}

.attachment.failed .att-icon {
  color: var(--td-error-color);
}

.attachment:not(.ready):not(.failed) .att-icon :deep(svg) {
  animation: spin 1s linear infinite;
}

.attachment.ready .att-icon {
  animation: bubble-in var(--dur) var(--ease-out);
}

.att-body {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.att-name {
  font: var(--td-font-body-small);
  color: var(--td-text-color-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.att-status {
  font-size: 11px;
  color: var(--td-text-color-placeholder);
}

/* ---------- 资料来源面板 ---------- */
.sources {
  width: 380px;
  flex-shrink: 0;
  overflow: hidden;
  border-left: 1px solid var(--td-component-stroke);
  background: var(--td-bg-color-container);
}

/* 内容固定宽度，面板展开收起时文字不会被挤压重排 */
.sources-inner {
  display: flex;
  flex-direction: column;
  width: 380px;
  height: 100%;
}

.sources.overlay {
  position: fixed;
  inset: 0;
  z-index: 1500;
  width: auto;
  border: none;
}

.sources.overlay .sources-inner {
  width: 100%;
}

/* 宽屏：从右侧展开 */
.panel-enter-active,
.panel-leave-active {
  transition:
    width var(--dur) var(--ease-out),
    opacity var(--dur) var(--ease-out);
}

.panel-enter-from,
.panel-leave-to {
  width: 0;
  opacity: 0;
}

/* 窄屏：从底部滑出 */
.sheet-enter-active,
.sheet-leave-active {
  transition: transform var(--dur) var(--ease-out);
}

.sheet-enter-from,
.sheet-leave-to {
  transform: translateY(100%);
}

.src-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding: 14px 12px 10px 20px;
  border-bottom: 1px solid var(--td-component-stroke);
}

.src-title {
  font: var(--td-font-title-medium);
  font-weight: 600;
}

.src-sub {
  margin-top: 2px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.src-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px 12px 24px;
}

.src-item {
  padding: 12px;
  margin-bottom: 8px;
  border-radius: var(--td-radius-large);
  cursor: pointer;
  transition: background var(--dur-fast);
  animation: rise var(--dur) var(--ease-out) both;
}

.src-item:nth-child(2) { animation-delay: 30ms; }
.src-item:nth-child(3) { animation-delay: 60ms; }
.src-item:nth-child(4) { animation-delay: 90ms; }
.src-item:nth-child(5) { animation-delay: 120ms; }
.src-item:nth-child(n + 6) { animation-delay: 150ms; }

.src-full {
  animation: rise var(--dur) var(--ease-out);
}

.src-item:hover {
  background: var(--td-bg-color-container-hover);
}

.src-item.open {
  background: var(--td-bg-color-secondarycontainer);
}

.src-item-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.src-item:not(.cited) .cite {
  background: var(--td-bg-color-component);
  color: var(--td-text-color-secondary);
}

.src-doc {
  flex: 1;
  min-width: 0;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.src-meta {
  margin-top: 4px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.src-snippet {
  margin-top: 6px;
  font: var(--td-font-body-small);
  line-height: 1.7;
  color: var(--td-text-color-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.src-full {
  margin: 10px 0 0;
  padding: 12px;
  max-height: 50vh;
  overflow-y: auto;
  border-radius: var(--td-radius-medium);
  background: var(--td-bg-color-container);
  font-family: inherit;
  font: var(--td-font-body-medium);
  line-height: 1.8;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  cursor: text;
}

.src-missing,
.src-loading {
  margin-top: 10px;
  padding: 12px;
  border-radius: var(--td-radius-medium);
  background: var(--td-bg-color-container);
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

@media (max-width: 767px) {
  .thread {
    padding: 12px 16px 32px;
  }

  .composer-area {
    padding: 0 12px 8px;
  }

  .greeting {
    padding: 0 16px 24px;
  }

  .suggest {
    flex-wrap: wrap;
  }

  .suggest-ops {
    width: 100%;
    justify-content: flex-end;
  }

  /* 手机上与 ChatGPT 一样，输入框始终在底部 */
  .conv.empty .composer-area {
    margin-bottom: 0;
  }

  .greeting {
    margin: auto;
  }

  .pill-text {
    display: none;
  }
}

</style>
