<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import { AddIcon, ChevronRightIcon, MoreIcon, SearchIcon } from 'tdesign-icons-vue-next'
import { kbApi, type Kb } from '../api'
import { formatTime } from '../utils/format'
import { confirm } from '../utils/confirm'
import { useWorkspaceStore } from '../stores/workspace'
import { useSessionStore } from '../stores/sessions'
import TopBar from '../components/TopBar.vue'

const route = useRoute()
const router = useRouter()
const ws = useWorkspaceStore()
const sessions = useSessionStore()
const loading = ref(false)
const keyword = ref('')

const filtered = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return ws.kbs
  return ws.kbs.filter((kb) => kb.name.toLowerCase().includes(k) || (kb.description ?? '').toLowerCase().includes(k))
})

async function load() {
  loading.value = true
  try {
    await ws.loadKbs()
  } finally {
    loading.value = false
  }
}

function enter(kb: Kb, name: 'chat' | 'documents') {
  ws.setCurrent({ id: kb.id, name: kb.name })
  router.push({ name, params: { kbId: kb.id } })
}

function statusOf(kb: Kb) {
  if (kb.docCount === 0) return '暂无文档'
  if (kb.readyCount === kb.docCount) return `${kb.docCount} 份文档`
  return `${kb.readyCount}/${kb.docCount} 份文档可检索`
}

// ---------- 新建 / 编辑 ----------

const dialog = reactive({ visible: false, editingId: 0, name: '', description: '', saving: false })

function openCreate() {
  Object.assign(dialog, { visible: true, editingId: 0, name: '', description: '' })
}

function openEdit(kb: Kb) {
  Object.assign(dialog, { visible: true, editingId: kb.id, name: kb.name, description: kb.description || '' })
}

async function save() {
  if (!dialog.name.trim()) {
    MessagePlugin.warning('请输入知识库名称')
    return
  }
  dialog.saving = true
  try {
    if (dialog.editingId) {
      await kbApi.update(dialog.editingId, dialog.name, dialog.description)
      MessagePlugin.success('已保存')
      dialog.visible = false
      await load()
    } else {
      const kb = await kbApi.create(dialog.name, dialog.description)
      dialog.visible = false
      MessagePlugin.success('已创建，接下来上传文档')
      await load()
      enter(kb, 'documents')
    }
  } finally {
    dialog.saving = false
  }
}

async function remove(kb: Kb) {
  const ok = await confirm({
    header: '删除知识库',
    body: `将永久删除知识库“${kb.name}”及其中的 ${kb.docCount} 个文档、全部索引和对话记录，无法恢复。`,
    confirmText: '删除',
    danger: true,
  })
  if (!ok) return
  await kbApi.remove(kb.id)
  sessions.removeByKb(kb.id)
  MessagePlugin.success('已删除')
  await load()
}

const moreOptions = [
  { content: '文档管理', value: 'documents' },
  { content: '编辑信息', value: 'edit' },
  { content: '删除', value: 'remove', theme: 'error' as const },
]

function onMore(kb: Kb, value: string | number | undefined) {
  if (value === 'documents') enter(kb, 'documents')
  else if (value === 'edit') openEdit(kb)
  else if (value === 'remove') remove(kb)
}

onMounted(async () => {
  await load()
  if (route.query.create) openCreate()
})
</script>

<template>
  <div class="page">
    <TopBar />
    <div class="scroll">
      <div class="inner">
        <div class="head anim-rise">
          <div>
            <h1>知识库</h1>
            <p class="sub">每个知识库是一组资料，提问时只在选中的知识库里检索</p>
          </div>
          <t-button shape="round" @click="openCreate">
            <template #icon><AddIcon /></template>
            新建
          </t-button>
        </div>

        <t-input v-model="keyword" size="large" placeholder="搜索知识库" clearable class="search anim-rise" style="animation-delay: 60ms">
          <template #prefix-icon><SearchIcon /></template>
        </t-input>

        <div class="list-wrap">
          <div v-if="loading && !ws.kbs.length" class="skeleton">
            <div v-for="i in 3" :key="i" class="sk-row">
              <t-skeleton animation="gradient" :row-col="[{ type: 'rect', width: '44px', height: '44px' }]" />
              <t-skeleton
                class="sk-body"
                animation="gradient"
                :row-col="[{ width: '36%' }, { width: '80%' }, { width: '28%', height: '12px' }]"
              />
            </div>
          </div>
          <TransitionGroup v-else-if="filtered.length" name="row" tag="div" class="list">
            <div
              v-for="(kb, i) in filtered"
              :key="kb.id"
              :style="{ animationDelay: `${100 + Math.min(i, 8) * 40}ms` }"
              class="row anim-rise"
              :class="{ current: ws.current?.id === kb.id }"
              @click="enter(kb, 'chat')"
            >
              <div class="avatar">{{ kb.name.slice(0, 1) }}</div>
              <div class="row-body">
                <div class="row-title">
                  <span class="name">{{ kb.name }}</span>
                  <t-tag v-if="ws.current?.id === kb.id" size="small" theme="primary" variant="light">当前</t-tag>
                </div>
                <div class="desc">{{ kb.description || '暂无描述' }}</div>
                <div class="meta">{{ statusOf(kb) }} · 更新于 {{ formatTime(kb.updatedAt) }}</div>
              </div>
              <span class="row-ops" @click.stop>
                <t-dropdown
                  :options="moreOptions"
                  trigger="click"
                  placement="bottom-right"
                  @click="(d: { value?: string | number }) => onMore(kb, d.value)"
                >
                  <t-button variant="text" shape="square"><MoreIcon /></t-button>
                </t-dropdown>
              </span>
              <ChevronRightIcon class="chevron" />
            </div>
          </TransitionGroup>
          <div v-else-if="!loading" class="empty anim-rise">
            <t-empty
              :title="keyword ? '没有匹配的知识库' : '还没有知识库'"
              :description="keyword ? '换个关键词试试' : '新建一个知识库，上传笔记或文档后就可以开始提问'"
            >
              <template v-if="!keyword" #action>
                <t-button shape="round" @click="openCreate">新建知识库</t-button>
              </template>
            </t-empty>
          </div>
        </div>
      </div>
    </div>

    <t-dialog
      v-model:visible="dialog.visible"
      :header="dialog.editingId ? '编辑知识库' : '新建知识库'"
      width="min(480px, 92vw)"
      :confirm-btn="{ content: '保存', loading: dialog.saving }"
      @confirm="save"
    >
      <t-form label-align="top" @submit="save">
        <t-form-item label="名称" required-mark>
          <t-input v-model="dialog.name" :maxlength="100" show-limit-number placeholder="例如：Java 课程笔记" />
        </t-form-item>
        <t-form-item label="描述">
          <t-textarea
            v-model="dialog.description"
            :maxlength="500"
            :autosize="{ minRows: 3, maxRows: 6 }"
            placeholder="这个知识库收录哪些资料（可选）"
          />
        </t-form-item>
      </t-form>
    </t-dialog>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.inner {
  max-width: 768px;
  margin: 0 auto;
  padding: 8px 24px 48px;
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.head h1 {
  margin: 0;
  font: var(--td-font-headline-small);
  font-weight: 600;
}

.sub {
  margin: 6px 0 0;
  color: var(--td-text-color-secondary);
}

.search :deep(.t-input) {
  border-radius: var(--td-radius-round);
}

.list-wrap {
  display: block;
  min-height: 120px;
  margin-top: 16px;
}

.skeleton {
  display: flex;
  flex-direction: column;
}

.sk-row {
  display: flex;
  gap: 14px;
  padding: 14px 12px;
}

.sk-body {
  flex: 1;
}

.row-leave-active {
  transition: opacity var(--dur) var(--ease-out), transform var(--dur) var(--ease-out);
}

.row-leave-to {
  opacity: 0;
  transform: translateX(16px);
}

.row-move {
  transition: transform var(--dur) var(--ease-out);
}

.row {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 12px;
  border-radius: 16px;
  cursor: pointer;
  transition: background var(--dur-fast), transform var(--dur-fast) var(--ease-out);
}

.row:hover .chevron {
  transform: translateX(3px);
  color: var(--td-brand-color);
}

.row:hover {
  background: var(--td-bg-color-container-hover);
}

.avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  flex-shrink: 0;
  border-radius: 12px;
  background: var(--td-brand-color-light);
  color: var(--td-brand-color);
  font: var(--td-font-title-large);
  font-weight: 600;
}

.row-body {
  flex: 1;
  min-width: 0;
}

.row-title {
  display: flex;
  align-items: center;
  gap: 8px;
}

.name {
  font: var(--td-font-title-medium);
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.desc {
  margin-top: 2px;
  font: var(--td-font-body-medium);
  color: var(--td-text-color-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.meta {
  margin-top: 4px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.row-ops {
  flex-shrink: 0;
}

.chevron {
  flex-shrink: 0;
  color: var(--td-text-color-placeholder);
  transition: transform var(--dur-fast) var(--ease-out), color var(--dur-fast);
}

.empty {
  padding: 56px 0;
}

@media (max-width: 767px) {
  .inner {
    padding: 0 16px 32px;
  }

  .chevron {
    display: none;
  }
}
</style>
