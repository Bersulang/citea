<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import {
  AddIcon,
  BookIcon,
  ChevronRightIcon,
  EditIcon,
  FolderIcon,
  FolderOpenIcon,
  MenuFoldIcon,
  MenuUnfoldIcon,
  MoreIcon,
  SearchIcon,
} from 'tdesign-icons-vue-next'
import AppLogo from '../components/AppLogo.vue'
import UserMenu from '../components/UserMenu.vue'
import SettingsDialog from '../components/SettingsDialog.vue'
import { kbApi, type Kb, type Session } from '../api'
import { useModelStore } from '../stores/models'
import { useSystemStore } from '../stores/system'
import { useWorkspaceStore } from '../stores/workspace'
import { useSessionStore } from '../stores/sessions'
import { useUiStore } from '../stores/ui'
import { confirm } from '../utils/confirm'

const EXPANDED_KEY = 'kbqa_kb_expanded'
const DEFAULT_VISIBLE = 5

const route = useRoute()
const router = useRouter()
const system = useSystemStore()
const ws = useWorkspaceStore()
const sessions = useSessionStore()
const ui = useUiStore()
const models = useModelStore()

/** 宽屏收起后的悬浮预览模式 */
const floating = computed(() => !ui.narrow && ui.collapsed)

onMounted(async () => {
  system.load().catch(() => {})
  models.load().catch(() => {})
  models.loadEmbeddings().catch(() => {})
  await Promise.all([ws.loadKbs().catch(() => {}), sessions.loadAll().catch(() => {})])
  ensureDefaultExpanded()
})

// 窄屏下跳转页面后自动收起抽屉；宽屏悬浮态下选完页面也收起
watch(
  () => route.fullPath,
  () => {
    ui.mobileOpen = false
    if (floating.value && !ui.peekLocked) ui.requestPeekClose(80)
  },
)

// 当前知识库变化时自动展开该知识库
watch(
  () => ws.current?.id,
  (id) => {
    if (id != null && !expandedIds.value.has(id)) {
      toggleKbExpand(id, true)
    }
  },
)

function newChat(targetKbId?: number) {
  const id = targetKbId ?? ws.current?.id ?? ws.kbs[0]?.id
  if (id != null) {
    const kb = ws.kbs.find((k) => k.id === id)
    if (kb) ws.setCurrent({ id: kb.id, name: kb.name })
    toggleKbExpand(id, true)
    router.push({ name: 'chat', params: { kbId: id } })
  } else {
    router.push({ name: 'home' })
  }
}

// ---------- 知识库展开 / 折叠状态 ----------

const expandedIds = ref<Set<number>>(readExpanded())
const showAllKbIds = ref<Set<number>>(new Set())

function readExpanded(): Set<number> {
  try {
    const arr = JSON.parse(localStorage.getItem(EXPANDED_KEY) || 'null')
    if (Array.isArray(arr)) return new Set(arr.filter((x) => typeof x === 'number'))
  } catch {
    /* 忽略 */
  }
  return new Set()
}

function persistExpanded() {
  try {
    localStorage.setItem(EXPANDED_KEY, JSON.stringify([...expandedIds.value]))
  } catch {
    /* 忽略 */
  }
}

function ensureDefaultExpanded() {
  const valid = new Set(ws.kbs.map((k) => k.id))
  const cleaned = new Set([...expandedIds.value].filter((id) => valid.has(id)))
  if (!cleaned.size) {
    if (ws.current && valid.has(ws.current.id)) cleaned.add(ws.current.id)
    else if (ws.kbs[0]) cleaned.add(ws.kbs[0].id)
  }
  expandedIds.value = cleaned
  persistExpanded()
}

function toggleKbExpand(id: number, forceOpen?: boolean) {
  const next = new Set(expandedIds.value)
  if (forceOpen === true) next.add(id)
  else if (forceOpen === false) next.delete(id)
  else if (next.has(id)) next.delete(id)
  else next.add(id)
  expandedIds.value = next
  persistExpanded()
}

function toggleShowAll(kbId: number) {
  const next = new Set(showAllKbIds.value)
  if (next.has(kbId)) next.delete(kbId)
  else next.add(kbId)
  showAllKbIds.value = next
}

// ---------- 全局搜索对话 ----------

const searching = ref(false)
const keyword = ref('')

watch(searching, (v) => ui.setPeekLock('search', v))

function toggleSearch() {
  searching.value = !searching.value
  keyword.value = ''
  if (searching.value) {
    nextTick(() => document.querySelector<HTMLInputElement>('.sb-search input')?.focus())
  }
}

// ---------- 知识库树数据（按最近活跃排序，支持跨库搜索） ----------

interface KbTreeNode {
  kb: Kb
  sessions: Session[]
  visibleSessions: Session[]
  hiddenCount: number
  expanded: boolean
}

const kbTree = computed<KbTreeNode[]>(() => {
  const k = keyword.value.trim().toLowerCase()
  const nodes: KbTreeNode[] = []
  for (const kb of ws.kbs) {
    const allForKb = sessions.listFor(kb.id)
    if (k) {
      const kbMatch = kb.name.toLowerCase().includes(k)
      const matched = kbMatch ? allForKb : allForKb.filter((s) => s.title.toLowerCase().includes(k))
      if (!kbMatch && !matched.length) continue
      nodes.push({
        kb,
        sessions: matched,
        visibleSessions: matched,
        hiddenCount: 0,
        expanded: true,
      })
    } else {
      const isExpanded = expandedIds.value.has(kb.id)
      const showAll = showAllKbIds.value.has(kb.id)
      const visible = showAll ? allForKb : allForKb.slice(0, DEFAULT_VISIBLE)
      nodes.push({
        kb,
        sessions: allForKb,
        visibleSessions: visible,
        hiddenCount: Math.max(0, allForKb.length - visible.length),
        expanded: isExpanded,
      })
    }
  }
  return nodes
})

const activeSessionId = computed(() =>
  route.name === 'chat' && route.params.sessionId ? Number(route.params.sessionId) : null,
)

const activeKbId = computed(() => {
  if (route.params.kbId) return Number(route.params.kbId)
  return ws.current?.id ?? null
})

function openSession(s: Session) {
  if (editingId.value === s.id) return
  const kb = ws.kbs.find((k) => k.id === s.kbId)
  if (kb) ws.setCurrent({ id: kb.id, name: kb.name })
  router.push({ name: 'chat', params: { kbId: s.kbId, sessionId: s.id } })
}

// ---------- 知识库行操作 ----------

const kbOps = [
  { content: '文档管理', value: 'documents' },
  { content: '编辑信息', value: 'edit' },
  { content: '删除知识库', value: 'remove', theme: 'error' as const },
]

const kbEditDialog = reactive({ visible: false, id: 0, name: '', description: '', saving: false })

function onKbOp(kb: Kb, value: string | number | undefined) {
  if (value === 'documents') {
    ws.setCurrent({ id: kb.id, name: kb.name })
    router.push({ name: 'documents', params: { kbId: kb.id } })
  } else if (value === 'edit') {
    Object.assign(kbEditDialog, {
      visible: true,
      id: kb.id,
      name: kb.name,
      description: kb.description ?? '',
      saving: false,
    })
  } else if (value === 'remove') {
    removeKb(kb)
  }
}

async function saveKbEdit() {
  if (!kbEditDialog.name.trim()) {
    MessagePlugin.warning('请输入知识库名称')
    return
  }
  kbEditDialog.saving = true
  try {
    await kbApi.update(kbEditDialog.id, kbEditDialog.name.trim(), kbEditDialog.description.trim())
    await ws.loadKbs()
    kbEditDialog.visible = false
    MessagePlugin.success('已保存')
  } finally {
    kbEditDialog.saving = false
  }
}

async function removeKb(kb: Kb) {
  const ok = await confirm({
    header: '删除知识库',
    body: `将永久删除知识库“${kb.name}”及其中的 ${kb.docCount} 个文档、全部索引和对话记录，无法恢复。`,
    confirmText: '删除',
    danger: true,
  })
  if (!ok) return
  await kbApi.remove(kb.id)
  sessions.removeByKb(kb.id)
  await ws.loadKbs()
  MessagePlugin.success('已删除')
  if (activeKbId.value === kb.id) {
    if (ws.kbs[0]) {
      ws.setCurrent({ id: ws.kbs[0].id, name: ws.kbs[0].name })
      router.replace({ name: 'chat', params: { kbId: ws.kbs[0].id } })
    } else {
      ws.setCurrent(null)
      router.replace({ name: 'home' })
    }
  }
}

// ---------- 对话行操作 ----------

const sessionOps = [
  { content: '重命名', value: 'rename' },
  { content: '删除', value: 'remove', theme: 'error' as const },
]

const editingId = ref<number | null>(null)
const editTitle = ref('')

watch(editingId, (v) => ui.setPeekLock('rename', v !== null))

function onSessionOp(s: Session, value: string | number | undefined) {
  if (value === 'rename') {
    editingId.value = s.id
    editTitle.value = s.title
    nextTick(() => {
      const el = document.querySelector<HTMLInputElement>('.session.editing input')
      el?.focus()
      el?.select()
    })
  } else if (value === 'remove') {
    removeSession(s)
  }
}

async function saveRename() {
  const id = editingId.value
  if (id == null) return
  editingId.value = null
  const title = editTitle.value.trim()
  const old = sessions.findById(id)
  if (!title || !old || title === old.title) return
  await sessions.rename(id, title.slice(0, 100))
}

function onRenameKeydown(_v: unknown, { e }: { e: KeyboardEvent }) {
  if (e.key === 'Escape') editingId.value = null
}

async function removeSession(s: Session) {
  const ok = await confirm({
    header: '删除对话',
    body: `将删除“${s.title}”及其全部消息，无法恢复。`,
    confirmText: '删除',
    danger: true,
  })
  if (!ok) return
  await sessions.remove(s.id)
  if (activeSessionId.value === s.id) router.replace({ name: 'chat', params: { kbId: s.kbId } })
}

function onDropdownVisible(key: string, visible: boolean) {
  ui.setPeekLock(`dd-${key}`, visible)
}

onBeforeUnmount(() => {
  ui.setPeekLock('search', false)
  ui.setPeekLock('rename', false)
})
</script>

<template>
  <div class="shell">
    <!-- 宽屏完全收起时的左侧隐形热区：悬停触发悬浮展开 -->
    <div
      v-if="floating && !ui.peeking"
      class="peek-hotzone"
      @mouseenter="ui.requestPeekOpen(110)"
      @mouseleave="ui.requestPeekClose(180)"
    />

    <!-- 桌面端布局占位轨道：宽度平滑过渡，确保收起/恢复侧栏时主内容与侧栏同速滑动、绝不闪烁 -->
    <div v-if="!ui.narrow" class="side-spacer" :class="{ collapsed: ui.collapsed }" aria-hidden="true" />

    <aside
      class="side"
      :class="{
        docked: !ui.narrow && !ui.collapsed,
        floating,
        peeking: floating && ui.peeking,
        drawer: ui.narrow,
        open: ui.mobileOpen,
      }"
      @mouseenter="floating && ui.cancelPeekClose()"
      @mouseleave="floating && ui.requestPeekClose(220)"
    >
      <div class="sidebar">
        <div class="sb-top">
          <span class="clickable" @click="router.push({ name: 'home' })"><AppLogo /></span>
          <span class="sb-top-ops">
            <t-tooltip content="搜索对话" placement="bottom">
              <t-button variant="text" shape="square" :class="{ on: searching }" @click="toggleSearch">
                <SearchIcon />
              </t-button>
            </t-tooltip>
            <t-tooltip
              :content="ui.narrow ? '关闭' : floating ? '固定展开侧边栏' : '收起侧边栏'"
              placement="bottom"
            >
              <t-button variant="text" shape="square" @click="ui.toggleSidebar()">
                <MenuUnfoldIcon v-if="floating" />
                <MenuFoldIcon v-else />
              </t-button>
            </t-tooltip>
          </span>
        </div>

        <nav class="sb-nav">
          <button type="button" class="sb-item" @click="newChat()">
            <EditIcon /><span>新对话</span>
          </button>
          <button
            type="button"
            class="sb-item"
            :class="{ active: route.name === 'kbs' }"
            @click="router.push({ name: 'kbs' })"
          >
            <BookIcon /><span>知识库</span>
          </button>
        </nav>

        <div class="sb-history">
          <Transition name="fade">
            <div v-if="searching" class="sb-search">
              <t-input
                v-model="keyword"
                size="small"
                clearable
                placeholder="搜索全部知识库对话"
                @keydown="(_v: unknown, { e }: { e: KeyboardEvent }) => e.key === 'Escape' && toggleSearch()"
              >
                <template #prefix-icon><SearchIcon /></template>
              </t-input>
            </div>
          </Transition>

          <div class="sb-section-head">
            <span>知识库对话</span>
            <t-tooltip content="新建知识库" placement="right">
              <t-button
                size="small"
                variant="text"
                shape="square"
                class="sb-section-add"
                @click="router.push({ name: 'kbs', query: { create: '1' } })"
              >
                <AddIcon />
              </t-button>
            </t-tooltip>
          </div>

          <div v-if="sessions.loading && !ws.kbs.length" class="sb-skeleton">
            <t-skeleton
              v-for="i in 5"
              :key="i"
              animation="gradient"
              :row-col="[{ width: `${88 - i * 8}%`, height: '14px' }]"
            />
          </div>

          <template v-else-if="kbTree.length">
            <div v-for="node in kbTree" :key="node.kb.id" class="kb-block">
              <!-- 一级：知识库项目行 -->
              <div
                class="sb-item kb-row"
                :class="{ current: activeKbId === node.kb.id }"
                @click="toggleKbExpand(node.kb.id)"
              >
                <ChevronRightIcon class="kb-arrow" :class="{ open: node.expanded }" />
                <FolderOpenIcon v-if="node.expanded" class="kb-folder" />
                <FolderIcon v-else class="kb-folder" />
                <span class="kb-name" :title="node.kb.name">{{ node.kb.name }}</span>
                <span class="kb-ops" @click.stop>
                  <t-tooltip content="在此知识库新建对话" placement="top">
                    <t-button size="small" variant="text" shape="square" @click="newChat(node.kb.id)">
                      <EditIcon />
                    </t-button>
                  </t-tooltip>
                  <t-dropdown
                    :options="kbOps"
                    trigger="click"
                    placement="bottom-left"
                    :popup-props="{ onVisibleChange: (v: boolean) => onDropdownVisible(`kb-${node.kb.id}`, v) }"
                    @click="(d: { value?: string | number }) => onKbOp(node.kb, d.value)"
                  >
                    <t-button size="small" variant="text" shape="square"><MoreIcon /></t-button>
                  </t-dropdown>
                </span>
              </div>

              <!-- 二级：该知识库下的对话列表 -->
              <div class="kb-threads-wrap" :class="{ open: node.expanded }">
                <div class="kb-threads">
                  <template v-if="node.visibleSessions.length">
                    <TransitionGroup name="sb-list">
                      <div
                        v-for="s in node.visibleSessions"
                        :key="s.id"
                        class="sb-item session"
                        :class="{ active: s.id === activeSessionId, editing: s.id === editingId }"
                        @click="openSession(s)"
                      >
                        <t-input
                          v-if="s.id === editingId"
                          v-model="editTitle"
                          size="small"
                          autofocus
                          :maxlength="100"
                          @enter="saveRename"
                          @blur="saveRename"
                          @keydown="onRenameKeydown"
                        />
                        <template v-else>
                          <span class="session-title" :title="s.title">{{ s.title }}</span>
                          <span class="session-more" @click.stop>
                            <t-dropdown
                              :options="sessionOps"
                              trigger="click"
                              placement="bottom-left"
                              :popup-props="{ onVisibleChange: (v: boolean) => onDropdownVisible(`s-${s.id}`, v) }"
                              @click="(d: { value?: string | number }) => onSessionOp(s, d.value)"
                            >
                              <t-button size="small" variant="text" shape="square"><MoreIcon /></t-button>
                            </t-dropdown>
                          </span>
                        </template>
                      </div>
                    </TransitionGroup>
                    <button
                      v-if="node.hiddenCount > 0"
                      type="button"
                      class="kb-more-btn"
                      @click="toggleShowAll(node.kb.id)"
                    >
                      展开更多（还有 {{ node.hiddenCount }} 条）
                    </button>
                    <button
                      v-else-if="!keyword && node.sessions.length > DEFAULT_VISIBLE"
                      type="button"
                      class="kb-more-btn"
                      @click="toggleShowAll(node.kb.id)"
                    >
                      收起部分对话
                    </button>
                  </template>
                  <div v-else class="kb-empty">暂无对话</div>
                </div>
              </div>
            </div>
          </template>

          <p v-else-if="keyword" class="sb-hint">没有匹配“{{ keyword }}”的知识库或对话</p>
          <p v-else class="sb-hint">还没有知识库，点击上方 + 新建一个</p>
        </div>

        <div class="sb-bottom">
          <UserMenu />
        </div>
      </div>
    </aside>

    <Transition name="fade">
      <div v-if="ui.narrow && ui.mobileOpen" class="backdrop" @click="ui.mobileOpen = false" />
    </Transition>

    <SettingsDialog />

    <t-dialog
      v-model:visible="kbEditDialog.visible"
      header="编辑知识库"
      width="min(460px, 92vw)"
      :confirm-btn="{ content: '保存', loading: kbEditDialog.saving }"
      @confirm="saveKbEdit"
    >
      <t-form label-align="top" @submit="saveKbEdit">
        <t-form-item label="名称" required-mark>
          <t-input v-model="kbEditDialog.name" :maxlength="100" placeholder="知识库名称" />
        </t-form-item>
        <t-form-item label="描述">
          <t-textarea
            v-model="kbEditDialog.description"
            :maxlength="500"
            :autosize="{ minRows: 3, maxRows: 5 }"
            placeholder="这个知识库收录哪些资料（可选）"
          />
        </t-form-item>
      </t-form>
    </t-dialog>

    <main class="main">
      <router-view v-slot="{ Component, route: r }">
        <!-- 切换页面或知识库时淡入；同一知识库内切换对话不重建页面 -->
        <Transition name="page" mode="out-in">
          <component :is="Component" :key="String(r.name) + ':' + String(r.params.kbId ?? '')" />
        </Transition>
      </router-view>
    </main>
  </div>
</template>

<style scoped>
.shell {
  display: flex;
  height: 100%;
  background: var(--td-bg-color-container);
}

.clickable {
  cursor: pointer;
}

/* 左侧边缘悬停热区（宽屏完全收起时启用） */
.peek-hotzone {
  position: fixed;
  inset: 0 auto 0 0;
  width: 16px;
  z-index: 1800;
}

/* 桌面端文档流占位轨道：与固定侧栏完全同步过渡 */
.side-spacer {
  width: 264px;
  flex-shrink: 0;
  transition: width 0.34s cubic-bezier(0.22, 1, 0.36, 1);
}

.side-spacer.collapsed {
  width: 0;
}

/* ---------- 侧边栏外壳：始终 fixed 满高定位（264px × 100%），固定态与悬浮态零位置偏移 ---------- */
.side {
  position: fixed;
  top: 0;
  bottom: 0;
  left: 0;
  width: 264px;
  z-index: 40;
  overflow: hidden;
  background: var(--sidebar-bg);
  border-right: 1px solid var(--td-component-stroke);
  border-radius: 0;
  box-shadow: 0 0 0 rgba(0, 0, 0, 0);
  transform: translate3d(0, 0, 0);
  will-change: transform;
  transition:
    transform 0.34s cubic-bezier(0.22, 1, 0.36, 1),
    box-shadow 0.34s cubic-bezier(0.22, 1, 0.36, 1),
    border-radius 0.34s cubic-bezier(0.22, 1, 0.36, 1),
    border-color 0.34s ease;
}

/* 宽屏完全收起：平滑滑出屏幕左侧；悬停时原位满高滑入，点击恢复固定时仅淡去阴影无任何位移闪跳 */
.side.floating {
  z-index: 1900;
  transform: translate3d(-100%, 0, 0);
  border-right-color: transparent;
  border-radius: 0 14px 14px 0;
  pointer-events: none;
}

.side.floating.peeking {
  transform: translate3d(0, 0, 0);
  box-shadow: var(--floating-shadow);
  pointer-events: auto;
}

.side.drawer {
  z-index: 2000;
  width: min(300px, 86vw);
  border-right-color: transparent;
  border-radius: 0;
  transform: translate3d(-100%, 0, 0);
  transition:
    transform 0.32s cubic-bezier(0.22, 1, 0.36, 1),
    box-shadow 0.32s ease;
}

.side.drawer.open {
  transform: translate3d(0, 0, 0);
  box-shadow: var(--td-shadow-3);
}

/* ---------- 侧边栏内部 ---------- */
.sidebar {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
}

.sb-skeleton {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 16px 10px;
}

/* 对话记录进入、离开 */
.sb-list-enter-active,
.sb-list-leave-active {
  transition:
    opacity var(--dur) var(--ease-out),
    transform var(--dur) var(--ease-out);
}

.sb-list-enter-from {
  opacity: 0;
  transform: translateX(-8px);
}

.sb-list-leave-to {
  opacity: 0;
  transform: translateX(8px);
}

.backdrop {
  position: fixed;
  inset: 0;
  z-index: 1999;
  background: var(--td-mask-active);
}

.sb-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 56px;
  flex-shrink: 0;
  padding: 0 8px 0 14px;
}

.sb-top-ops {
  display: flex;
  align-items: center;
}

.sb-top-ops .on {
  background: var(--sidebar-item-active);
}

.sb-search {
  padding: 2px 2px 8px;
}

.sb-nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex-shrink: 0;
  padding: 4px 8px 6px;
}

.sb-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 36px;
  padding: 0 10px;
  border: none;
  border-radius: 11px;
  background: transparent;
  color: var(--td-text-color-primary);
  font: var(--td-font-body-medium);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast);
}

.sb-item:active {
  transform: scale(0.985);
}

.sb-item:hover {
  background: var(--sidebar-item-hover);
}

.sb-item.active {
  background: var(--sidebar-item-active);
}

.sb-item :deep(.t-icon) {
  font-size: 17px;
  flex-shrink: 0;
}

.sb-history {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 4px 8px 12px;
}

.sb-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 6px 4px 10px;
  font: var(--td-font-body-small);
  font-weight: 500;
  color: var(--td-text-color-placeholder);
}

.sb-section-add {
  color: var(--td-text-color-placeholder);
}

.sb-section-add:hover {
  color: var(--td-text-color-primary);
}

/* ---------- Codex 风格知识库树 ---------- */
.kb-block {
  margin-bottom: 2px;
}

.kb-row {
  gap: 6px;
  padding: 0 4px 0 8px;
  min-height: 36px;
  color: var(--td-text-color-secondary);
}

.kb-row.current {
  color: var(--td-text-color-primary);
  font-weight: 600;
}

.kb-arrow {
  font-size: 14px !important;
  color: var(--td-text-color-placeholder);
  transition: transform var(--dur-fast) var(--ease-out);
}

.kb-arrow.open {
  transform: rotate(90deg);
}

.kb-folder {
  font-size: 16px !important;
  color: var(--td-text-color-secondary);
}

.kb-row.current .kb-folder {
  color: var(--td-brand-color);
}

.kb-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kb-ops {
  display: none;
  align-items: center;
  flex-shrink: 0;
}

.kb-row:hover .kb-ops {
  display: inline-flex;
}

/* 平滑展开 / 折叠子对话列表 */
.kb-threads-wrap {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition:
    grid-template-rows var(--dur) var(--ease-out),
    opacity var(--dur-fast) var(--ease-out);
}

.kb-threads-wrap.open {
  grid-template-rows: 1fr;
  opacity: 1;
}

.kb-threads {
  overflow: hidden;
  margin-left: 15px;
  padding-left: 8px;
  border-left: 1px solid var(--td-component-stroke);
}

.session {
  min-height: 34px;
  padding: 0 4px 0 10px;
  margin-top: 1px;
  font-size: 13.5px;
}

.session-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.session-more {
  display: none;
  flex-shrink: 0;
}

.session:hover .session-more,
.session.active .session-more {
  display: inline-flex;
}

.session.editing {
  background: var(--td-bg-color-container);
  padding: 0 4px;
}

.session.editing :deep(.t-input__wrap) {
  width: 100%;
}

.kb-more-btn {
  display: block;
  width: 100%;
  padding: 5px 10px;
  margin-top: 2px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--td-text-color-placeholder);
  font: var(--td-font-body-small);
  text-align: left;
  cursor: pointer;
  transition: color var(--dur-fast), background var(--dur-fast);
}

.kb-more-btn:hover {
  color: var(--td-text-color-primary);
  background: var(--sidebar-item-hover);
}

.kb-empty {
  padding: 5px 10px 7px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.sb-hint {
  margin: 12px 10px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.sb-bottom {
  flex-shrink: 0;
  padding: 8px;
}

/* ---------- 主区域 ---------- */
.main {
  flex: 1;
  min-width: 0;
  height: 100%;
  overflow: hidden;
}

@media (hover: none) {
  .kb-ops,
  .session-more {
    display: inline-flex;
  }
}
</style>
