<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { DialogPlugin, MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { ChatIcon, CloseIcon, FileIcon, RefreshIcon, UploadIcon } from 'tdesign-icons-vue-next'
import TopBar from '../components/TopBar.vue'
import { ACCEPT, ACCEPT_TEXT, isAccepted } from '../utils/files'
import { docApi, type Chunk, type Doc, type DocStatus, type Kb } from '../api'
import { formatSize, formatTime } from '../utils/format'
import { confirm } from '../utils/confirm'
import { useSystemStore } from '../stores/system'
import { useWorkspaceStore } from '../stores/workspace'

const route = useRoute()
const router = useRouter()
const kbId = Number(route.params.kbId)
const system = useSystemStore()
const ws = useWorkspaceStore()


const kb = ref<Kb>()
const docs = ref<Doc[]>([])
const loading = ref(false)
const pending = ref<File[]>([])
const uploading = ref(false)
const dragging = ref(false)
const fileInput = ref<HTMLInputElement>()
let timer: number | undefined

const STATUS: Record<DocStatus, { text: string; theme: 'default' | 'warning' | 'success' | 'danger' }> = {
  PENDING: { text: '排队中', theme: 'default' },
  PROCESSING: { text: '建立索引中', theme: 'warning' },
  READY: { text: '可用', theme: 'success' },
  FAILED: { text: '失败', theme: 'danger' },
}

const busy = computed(() => docs.value.some((d) => d.status === 'PENDING' || d.status === 'PROCESSING'))
const readyCount = computed(() => docs.value.filter((d) => d.status === 'READY').length)
const chunkTotal = computed(() => docs.value.reduce((n, d) => n + (d.chunkCount ?? 0), 0))

// 知识库的索引模型与当前配置不一致时，需要按当前模型重建全部索引
const modelMismatch = computed(
  () =>
    !!kb.value &&
    !!system.info?.embeddingModel &&
    !!system.info?.embeddingDim &&
    (kb.value.embeddingModel !== system.info.embeddingModel || kb.value.embeddingDim !== system.info.embeddingDim),
)

const columns: PrimaryTableCol<Doc>[] = [
  { colKey: 'fileName', title: '文件名', minWidth: 180, ellipsis: true },
  { colKey: 'fileSize', title: '大小', width: 96 },
  { colKey: 'status', title: '状态', width: 86 },
  { colKey: 'chunks', title: '字数/分块', width: 104 },
  { colKey: 'createdAt', title: '上传时间', width: 124 },
  { colKey: 'op', title: '操作', width: 230, fixed: 'right' },
]

async function load(silent = false) {
  if (!silent) loading.value = true
  try {
    docs.value = await docApi.list(kbId)
  } finally {
    loading.value = false
  }
  // 有文档在处理时每 2 秒刷新一次状态
  clearTimeout(timer)
  if (busy.value) timer = window.setTimeout(() => load(true), 2000)
  else if (silent) kb.value = (await ws.loadKbs()).find((k) => k.id === kbId)
}

// ---------- 选择与上传 ----------

function addFiles(list: FileList | null | undefined) {
  if (!list) return
  const rejected: string[] = []
  for (const f of Array.from(list)) {
    if (isAccepted(f.name)) pending.value.push(f)
    else rejected.push(f.name)
  }
  if (rejected.length) MessagePlugin.warning(`不支持的文件类型：${rejected.join('、')}`)
}

function onPick(e: Event) {
  const input = e.target as HTMLInputElement
  addFiles(input.files)
  input.value = ''
}

function onDrop(e: DragEvent) {
  dragging.value = false
  addFiles(e.dataTransfer?.files)
}

async function upload() {
  if (!pending.value.length) return
  uploading.value = true
  try {
    const results = await docApi.upload(kbId, pending.value)
    const failed = results.filter((r) => !r.success)
    if (failed.length) {
      DialogPlugin.alert({
        header: `${results.length - failed.length} 个成功，${failed.length} 个失败`,
        body: failed.map((r) => `${r.fileName}：${r.message}`).join('\n'),
        theme: 'warning',
        confirmBtn: '知道了',
      })
    } else {
      MessagePlugin.success(`已上传 ${results.length} 个文件，正在建立索引`)
    }
    pending.value = []
    await load()
  } finally {
    uploading.value = false
  }
}

// ---------- 文档操作 ----------

async function remove(doc: Doc) {
  const ok = await confirm({
    header: '删除文档',
    body: `将删除“${doc.fileName}”及其全部索引，无法恢复。`,
    confirmText: '删除',
    danger: true,
  })
  if (!ok) return
  await docApi.remove(doc.id)
  MessagePlugin.success('已删除')
  await load()
}

async function reindex(doc: Doc) {
  await docApi.reindex(doc.id)
  MessagePlugin.success('已开始重建索引')
  await load()
}

async function reindexAll() {
  const target = system.info ? `${system.info.embeddingModel}（${system.info.embeddingDim} 维）` : '当前配置的模型'
  const ok = await confirm({
    header: '按当前模型重建全部索引',
    body: `将用 ${target} 重新生成该知识库全部 ${docs.value.length} 个文档的索引，期间这些文档暂时不能被检索。`,
    confirmText: '开始重建',
  })
  if (!ok) return
  const n = await docApi.reindexKb(kbId)
  MessagePlugin.success(`已提交 ${n} 个文档重建索引`)
  kb.value = (await ws.loadKbs()).find((k) => k.id === kbId)
  await load()
}

const drawer = ref({ visible: false, title: '', chunks: [] as Chunk[], loading: false })

async function showChunks(doc: Doc) {
  drawer.value = { visible: true, title: doc.fileName, chunks: [], loading: true }
  try {
    drawer.value.chunks = await docApi.chunks(doc.id)
  } finally {
    drawer.value.loading = false
  }
}

onMounted(async () => {
  system.load().catch(() => {})
  kb.value = (await ws.loadKbs()).find((k) => k.id === kbId)
  if (!kb.value) {
    MessagePlugin.error('知识库不存在')
    ws.setCurrent(null)
    router.replace({ name: 'home' })
    return
  }
  ws.setCurrent({ id: kb.value.id, name: kb.value.name })
  await load()
})
onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <div class="page">
    <TopBar>
      <span class="top-title">文档管理</span>
      <template #right>
        <t-button variant="text" @click="router.push({ name: 'chat', params: { kbId } })">
          <template #icon><ChatIcon /></template>
          去提问
        </t-button>
      </template>
    </TopBar>

    <div class="scroll">
      <div class="inner">
        <div v-if="!kb" class="head">
          <t-skeleton animation="gradient" :row-col="[{ type: 'rect', width: '56px', height: '56px' }]" />
          <t-skeleton class="head-body grow" animation="gradient" :row-col="[{ width: '40%', height: '24px' }, { width: '70%' }]" />
        </div>
        <div v-else class="head anim-rise">
          <div class="avatar">{{ kb.name.slice(0, 1) }}</div>
          <div class="head-body">
            <h1>{{ kb.name }}</h1>
            <p class="sub">{{ kb.description || '暂无描述' }}</p>
          </div>
        </div>

        <div class="facts anim-rise" style="animation-delay: 60ms">
          <div class="fact"><span class="fact-value">{{ docs.length }}</span><span class="fact-label">文档</span></div>
          <div class="fact"><span class="fact-value">{{ readyCount }}</span><span class="fact-label">可检索</span></div>
          <div class="fact"><span class="fact-value">{{ chunkTotal }}</span><span class="fact-label">分块</span></div>
          <div class="fact model">
            <span class="fact-value small">{{ kb?.embeddingModel }} · {{ kb?.embeddingDim }} 维</span>
            <span class="fact-label">索引使用的嵌入模型</span>
          </div>
        </div>

        <t-alert v-if="modelMismatch" theme="warning" class="block">
          <template #message>
            该知识库的索引由 {{ kb?.embeddingModel }}（{{ kb?.embeddingDim }} 维）生成，当前配置为
            {{ system.info?.embeddingModel }}（{{ system.info?.embeddingDim }} 维），需要重建索引后才能进行语义检索。
          </template>
          <template #operation>
            <t-link theme="primary" :disabled="busy || !docs.length" @click="reindexAll">立即重建</t-link>
          </template>
        </t-alert>

        <div
          class="drop block anim-rise"
          style="animation-delay: 120ms"
          :class="{ dragging }"
          role="button"
          tabindex="0"
          @click="fileInput?.click()"
          @keydown.enter="fileInput?.click()"
          @dragover.prevent="dragging = true"
          @dragleave.prevent="dragging = false"
          @drop.prevent="onDrop"
        >
          <UploadIcon class="drop-icon" />
          <div class="drop-text">把文件拖到这里，或 <span class="link">点击选择</span></div>
          <div class="drop-hint">
            支持 {{ ACCEPT_TEXT }}<template v-if="system.info">，单个文件不超过 {{ system.info.maxFileSizeMb }}MB</template
            >；扫描件和纯图片文档无法识别文字
          </div>
          <input ref="fileInput" type="file" multiple :accept="ACCEPT.join(',')" hidden @change="onPick" />
        </div>

        <div v-if="pending.length" class="pending">
          <div v-for="(f, i) in pending" :key="i" class="pending-item">
            <FileIcon />
            <span class="pending-name" :title="f.name">{{ f.name }}</span>
            <span class="muted">{{ formatSize(f.size) }}</span>
            <t-button size="small" variant="text" shape="square" @click="pending.splice(i, 1)"><CloseIcon /></t-button>
          </div>
          <div class="pending-bar">
            <t-button variant="text" @click="pending = []">清空</t-button>
            <t-button shape="round" :loading="uploading" @click="upload">上传 {{ pending.length }} 个文件</t-button>
          </div>
        </div>

        <div class="section-head block anim-rise" style="animation-delay: 180ms">
          <h2>文档</h2>
          <span v-if="busy" class="muted">有文档正在建立索引，状态会自动刷新</span>
          <span class="grow" />
          <t-button variant="text" size="small" :disabled="busy || !docs.length" @click="reindexAll">
            <template #icon><RefreshIcon /></template>
            按当前模型重建全部索引
          </t-button>
        </div>

        <t-table
          row-key="id"
          :data="docs"
          :columns="columns"
          :loading="loading"
          hover
          table-layout="fixed"
          class="table anim-rise"
          style="animation-delay: 220ms"
        >
          <template #fileSize="{ row }">{{ formatSize(row.fileSize) }}</template>
          <template #status="{ row }">
            <t-tooltip v-if="row.status === 'FAILED'" :content="row.errorMsg">
              <t-tag :theme="STATUS[row.status as DocStatus].theme" variant="light">
                {{ STATUS[row.status as DocStatus].text }}
              </t-tag>
            </t-tooltip>
            <t-tag v-else :theme="STATUS[row.status as DocStatus].theme" variant="light">
              {{ STATUS[row.status as DocStatus].text }}
            </t-tag>
          </template>
          <template #chunks="{ row }">{{ row.charCount ?? '-' }} / {{ row.chunkCount ?? '-' }}</template>
          <template #createdAt="{ row }">
            <t-tooltip :content="formatTime(row.createdAt)">{{ formatTime(row.createdAt).slice(5) }}</t-tooltip>
          </template>
          <template #op="{ row }">
            <t-link theme="primary" :disabled="row.status !== 'READY'" @click="showChunks(row)">查看分块</t-link>
            <t-link
              theme="primary"
              :disabled="row.status === 'PENDING' || row.status === 'PROCESSING'"
              class="op"
              @click="reindex(row)"
            >
              重建索引
            </t-link>
            <t-link theme="danger" class="op" @click="remove(row)">删除</t-link>
          </template>
          <template #empty>
            <t-empty title="还没有文档" :description="`在上方选择 ${ACCEPT_TEXT} 文件上传`" />
          </template>
        </t-table>
      </div>
    </div>

    <t-drawer v-model:visible="drawer.visible" :header="drawer.title" size="min(560px, 100vw)" :footer="false">
      <t-loading :loading="drawer.loading" size="small" class="drawer-body">
        <div v-for="c in drawer.chunks" :key="c.id" class="chunk">
          <div class="chunk-head">
            <t-tag size="small" theme="primary" variant="light">第 {{ c.chunkIndex + 1 }} 块</t-tag>
            <t-tag v-if="c.sourceType === 'TABLE'" size="small" theme="warning" variant="light">表格</t-tag>
            <span class="muted">{{ c.charCount }} 字</span>
          </div>
          <div v-if="c.headingPath" class="muted chunk-path">{{ c.headingPath }}</div>
          <pre class="chunk-content">{{ c.content }}</pre>
        </div>
      </t-loading>
    </t-drawer>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.top-title {
  padding-left: 8px;
  font: var(--td-font-title-medium);
  font-weight: 600;
}

.scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.inner {
  max-width: 880px;
  margin: 0 auto;
  padding: 8px 24px 48px;
}

.head {
  display: flex;
  align-items: center;
  gap: 16px;
}

.avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  flex-shrink: 0;
  border-radius: 14px;
  background: var(--td-brand-color-light);
  color: var(--td-brand-color);
  font: var(--td-font-headline-small);
  font-weight: 600;
}

.head-body {
  min-width: 0;
}

.head h1 {
  margin: 0;
  font: var(--td-font-headline-small);
  font-weight: 600;
}

.sub {
  margin: 4px 0 0;
  color: var(--td-text-color-secondary);
}

.facts {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 24px;
}

.fact {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 96px;
  padding: 12px 18px;
  border-radius: 18px;
  background: var(--td-bg-color-secondarycontainer);
}

.fact.model {
  flex: 1;
  min-width: 200px;
}

.fact-value {
  font: var(--td-font-title-large);
  font-weight: 600;
}

.fact-value.small {
  font: var(--td-font-body-large);
  font-weight: 500;
  line-height: 28px;
}

.fact-label {
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.block {
  margin-top: 24px;
}

.drop {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 28px 16px;
  border: 1px dashed var(--td-component-border);
  border-radius: 24px;
  cursor: pointer;
  transition: border-color var(--dur), background var(--dur), transform var(--dur) var(--ease-out);
}

.drop.dragging {
  transform: scale(1.01);
}

.drop:hover .drop-icon,
.drop.dragging .drop-icon {
  transform: translateY(-3px);
}

.drop:hover,
.drop.dragging {
  border-color: var(--td-brand-color);
  background: var(--td-brand-color-light);
}

.drop-icon {
  font-size: 28px;
  color: var(--td-brand-color);
  transition: transform var(--dur) var(--ease-out);
}

.drop-hint {
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.link {
  color: var(--td-brand-color);
}

.pending {
  margin-top: 12px;
}

.pending-item {
  animation: rise var(--dur) var(--ease-out) both;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border-radius: var(--td-radius-default);
}

.pending-item:hover {
  background: var(--td-bg-color-container-hover);
}

.pending-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pending-bar {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}

.section-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.section-head h2 {
  margin: 0;
  font: var(--td-font-title-medium);
  font-weight: 600;
}

.grow {
  flex: 1;
}

.op {
  margin-left: 12px;
}

.table {
  border: 1px solid var(--td-component-stroke);
  border-radius: 20px;
  overflow: hidden;
}

.table :deep(.t-table__content) {
  border-radius: 20px;
}

.drawer-body {
  display: block;
  min-height: 120px;
}

.chunk {
  animation: rise var(--dur) var(--ease-out) both;
  border: 1px solid var(--td-component-stroke);
  border-radius: var(--td-radius-large);
  padding: 12px;
  margin-bottom: 12px;
}

.chunk-head {
  display: flex;
  gap: 8px;
  align-items: center;
}

.chunk-path {
  margin-top: 6px;
}

.chunk-content {
  margin: 8px 0 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font-family: inherit;
  font: var(--td-font-body-medium);
  line-height: 1.75;
}

@media (max-width: 767px) {
  .inner {
    padding: 0 16px 32px;
  }

  .section-head {
    flex-wrap: wrap;
  }
}
</style>
