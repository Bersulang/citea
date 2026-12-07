<!-- 模型设置面板：参考 ZCode 的供应商主从结构，分为「对话模型」与「向量模型」，低门槛主流程 + 折叠开发者配置 -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { MessagePlugin } from 'tdesign-vue-next'
import {
  AddIcon,
  CheckCircleFilledIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  Delete1Icon,
  Edit1Icon,
  ErrorCircleFilledIcon,
  JumpIcon,
  RefreshIcon,
  SearchIcon,
} from 'tdesign-icons-vue-next'
import {
  embeddingApi,
  modelApi,
  type EmbeddingTestResult,
  type ModelTestResult,
  type ThinkingMode,
  type UserEmbeddingModel,
  type UserModel,
} from '../api'
import { resolveThinkingCapability, useModelStore } from '../stores/models'
import { useSystemStore } from '../stores/system'
import { confirm } from '../utils/confirm'
import ProviderIcon from './ProviderIcon.vue'

const models = useModelStore()
const system = useSystemStore()

const section = ref<'chat' | 'embedding'>('chat')

interface ProviderMeta {
  id: string
  label: string
  desc: string
  baseUrl: string
  keyUrl?: string
  optionalKey?: boolean
  supportsEmbedding?: boolean
}

const PROVIDERS: ProviderMeta[] = [
  {
    id: 'zhipu',
    label: '智谱 GLM',
    desc: 'BigModel 开放平台',
    baseUrl: 'https://open.bigmodel.cn/api/paas/v4',
    keyUrl: 'https://open.bigmodel.cn/usercenter/apikeys',
    supportsEmbedding: true,
  },
  {
    id: 'deepseek',
    label: 'DeepSeek',
    desc: 'DeepSeek 开放平台',
    baseUrl: 'https://api.deepseek.com/v1',
    keyUrl: 'https://platform.deepseek.com/api_keys',
    supportsEmbedding: false,
  },
  {
    id: 'qwen',
    label: '阿里云百炼',
    desc: '通义千问 DashScope',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    keyUrl: 'https://bailian.console.aliyun.com/',
    supportsEmbedding: true,
  },
  {
    id: 'kimi',
    label: 'Kimi',
    desc: 'Moonshot 月之暗面',
    baseUrl: 'https://api.moonshot.cn/v1',
    keyUrl: 'https://platform.moonshot.cn/console/api-keys',
    supportsEmbedding: false,
  },
  {
    id: 'openai',
    label: 'OpenAI',
    desc: 'GPT / o3 / Embedding',
    baseUrl: 'https://api.openai.com/v1',
    keyUrl: 'https://platform.openai.com/api-keys',
    supportsEmbedding: true,
  },
  {
    id: 'gemini',
    label: 'Gemini',
    desc: 'Google AI Studio',
    baseUrl: 'https://generativelanguage.googleapis.com/v1beta/openai',
    keyUrl: 'https://aistudio.google.com/apikey',
    supportsEmbedding: true,
  },
  {
    id: 'ollama',
    label: 'Ollama',
    desc: '本机私有模型，免密钥',
    baseUrl: 'http://localhost:11434/v1',
    optionalKey: true,
    supportsEmbedding: true,
  },
  {
    id: 'custom',
    label: '自定义供应商',
    desc: '任意 OpenAI 兼容接口',
    baseUrl: '',
    supportsEmbedding: true,
  },
]

const EMBEDDING_PROVIDERS = PROVIDERS.filter((p) => p.supportsEmbedding)

const THINKING_OPTIONS: { value: ThinkingMode; label: string }[] = [
  { value: 'auto', label: '自动识别（推荐）' },
  { value: 'levels', label: '支持开关与思考强度（不思考 / 低 / 中 / 高）' },
  { value: 'always', label: '始终开启思考（仅低 / 中 / 高）' },
  { value: 'none', label: '不支持思考' },
]

function detectProvider(baseUrl: string): ProviderMeta {
  const norm = baseUrl.trim().replace(/\/+$/, '').toLowerCase()
  return PROVIDERS.find((p) => p.baseUrl && p.baseUrl.toLowerCase() === norm) ?? PROVIDERS[PROVIDERS.length - 1]
}

/** 阻止点击密码框内显隐图标时触发失焦或向旁边按钮溢出蓝色文字选区 */
function preventSuffixBlur(e: MouseEvent) {
  if ((e.target as HTMLElement | null)?.closest('.t-input__suffix-icon')) {
    e.preventDefault()
  }
}

// ============================================================
// 对话模型（ZCode 风格：左侧供应商列表 + 右侧配置与模型开关）
// ============================================================

const chatView = ref<'manage' | 'pick' | 'create'>('manage')
const activeChatId = ref<number | null>(null)
const chatDevOpen = ref(false)
const chatSaving = ref(false)
const chatDiscoverLoading = ref(false)
const chatDiscoverErr = ref('')
const chatDiscovered = ref<string[]>([])
const chatFilter = ref('')
const chatManualInput = ref('')
const chatTest = reactive<{ state: 'idle' | 'testing' | 'ok' | 'fail'; result?: ModelTestResult; error?: string }>({
  state: 'idle',
})

const chatProvider = ref<ProviderMeta>(PROVIDERS[0])
const chatForm = reactive({
  name: '',
  baseUrl: '',
  apiKey: '',
  extraBody: '',
  thinkingMode: 'auto' as ThinkingMode,
})
const chatEnabled = ref<string[]>([])

const activeChatConfig = computed(() => models.list.find((m) => m.id === activeChatId.value) ?? null)

/** 右侧模型列表：合并「已启用模型」与「本次在线拉取的模型」，按启用优先展示 */
const chatRowModels = computed(() => {
  const seen = new Set<string>()
  const merged: string[] = []
  for (const id of chatEnabled.value) {
    if (!seen.has(id)) {
      seen.add(id)
      merged.push(id)
    }
  }
  for (const id of chatDiscovered.value) {
    if (!seen.has(id)) {
      seen.add(id)
      merged.push(id)
    }
  }
  const k = chatFilter.value.trim().toLowerCase()
  return k ? merged.filter((id) => id.toLowerCase().includes(k)) : merged
})

const chatDirty = computed(() => {
  if (chatView.value === 'create') return true
  const cur = activeChatConfig.value
  if (!cur) return false
  const origModels = cur.models?.length ? cur.models : [cur.model]
  const modelsChanged =
    origModels.length !== chatEnabled.value.length ||
    origModels.some((m, i) => m !== chatEnabled.value[i])
  return (
    modelsChanged ||
    chatForm.name.trim() !== cur.name ||
    chatForm.baseUrl.trim().replace(/\/+$/, '') !== cur.baseUrl ||
    chatForm.apiKey.trim().length > 0 ||
    (chatForm.extraBody.trim() || '') !== (cur.extraBody || '') ||
    chatForm.thinkingMode !== (cur.thinkingMode ?? 'auto')
  )
})

function loadChatDetail(cfg: UserModel) {
  activeChatId.value = cfg.id
  chatView.value = 'manage'
  chatProvider.value = detectProvider(cfg.baseUrl)
  Object.assign(chatForm, {
    name: cfg.name,
    baseUrl: cfg.baseUrl,
    apiKey: '',
    extraBody: cfg.extraBody ?? '',
    thinkingMode: cfg.thinkingMode ?? 'auto',
  })
  chatEnabled.value = [...(cfg.models?.length ? cfg.models : [cfg.model])]
  chatDiscovered.value = []
  chatDiscoverErr.value = ''
  chatFilter.value = ''
  chatManualInput.value = ''
  chatDevOpen.value = false
  chatTest.state = 'idle'
}

function startAddChatProvider() {
  chatView.value = 'pick'
  chatTest.state = 'idle'
  chatDiscoverErr.value = ''
}

function chooseChatProvider(p: ProviderMeta) {
  chatProvider.value = p
  chatView.value = 'create'
  Object.assign(chatForm, {
    name: p.id === 'custom' ? '' : p.label,
    baseUrl: p.baseUrl,
    apiKey: '',
    extraBody: '',
    thinkingMode: 'auto' as ThinkingMode,
  })
  chatEnabled.value = []
  chatDiscovered.value = []
  chatDiscoverErr.value = ''
  chatFilter.value = ''
  chatManualInput.value = ''
  chatDevOpen.value = false
  chatTest.state = 'idle'
}

function supportsThinking(modelId: string) {
  return resolveThinkingCapability(modelId, chatForm.baseUrl, chatForm.extraBody, chatForm.thinkingMode) !== 'none'
}

function thinkingTooltip(modelId: string) {
  const cap = resolveThinkingCapability(modelId, chatForm.baseUrl, chatForm.extraBody, chatForm.thinkingMode)
  return cap === 'always' ? '内置思考模式，可在对话中调节思考强度' : '支持思考模式，可在对话中开关或调节思考强度'
}

function toggleChatModel(modelId: string, on?: boolean) {
  const exists = chatEnabled.value.includes(modelId)
  const next = on ?? !exists
  if (next && !exists) chatEnabled.value = [...chatEnabled.value, modelId]
  else if (!next && exists) chatEnabled.value = chatEnabled.value.filter((x) => x !== modelId)
}

function addManualChatModel() {
  const id = chatManualInput.value.trim()
  if (!id) return
  if (id.length > 100) {
    MessagePlugin.warning('模型名称不能超过 100 个字符')
    return
  }
  toggleChatModel(id, true)
  chatManualInput.value = ''
}

async function discoverChatModels() {
  const baseUrl = chatForm.baseUrl.trim()
  if (!baseUrl || !/^https?:\/\//.test(baseUrl)) {
    chatDiscoverErr.value = '请先填写以 http:// 或 https:// 开头的接口地址'
    return
  }
  const rawKey = chatForm.apiKey.trim()
  const isNew = chatView.value === 'create'
  const apiKey = !rawKey && isNew && chatProvider.value.optionalKey ? 'ollama' : rawKey
  if (isNew && !apiKey) {
    chatDiscoverErr.value = '请先输入 API Key，再获取可用模型'
    return
  }
  chatDiscoverLoading.value = true
  chatDiscoverErr.value = ''
  try {
    const list = await modelApi.discover({
      id: isNew ? undefined : activeChatId.value ?? undefined,
      baseUrl,
      apiKey: apiKey || undefined,
    })
    chatDiscovered.value = list
    if (!list.length) {
      chatDiscoverErr.value = '接口未返回可用模型，可直接在下方手动添加'
    } else if (!chatEnabled.value.length) {
      chatEnabled.value = [list[0]]
    }
  } catch (e) {
    chatDiscoverErr.value = (e as Error).message || '获取模型失败，可手动添加模型名称'
  } finally {
    chatDiscoverLoading.value = false
  }
}

function validateChat(requireKey: boolean) {
  const name = (chatForm.name.trim() || chatProvider.value.label).slice(0, 50)
  const baseUrl = chatForm.baseUrl.trim()
  const rawKey = chatForm.apiKey.trim()
  const apiKey = !rawKey && requireKey && chatProvider.value.optionalKey ? 'ollama' : rawKey
  const list = [...chatEnabled.value]
  if (chatManualInput.value.trim() && !list.includes(chatManualInput.value.trim())) {
    list.push(chatManualInput.value.trim())
  }
  if (!baseUrl || !/^https?:\/\//.test(baseUrl)) return { err: '请填写有效的接口地址（http:// 或 https://）' }
  if (requireKey && !apiKey) return { err: '请填写 API Key' }
  if (!list.length) return { err: '请至少启用一个模型（点击“获取模型”或手动输入）' }
  if (chatForm.extraBody.trim()) {
    try {
      const v = JSON.parse(chatForm.extraBody)
      if (!v || typeof v !== 'object' || Array.isArray(v)) return { err: '附加参数必须是合法 JSON 对象' }
    } catch {
      return { err: '附加参数不是合法的 JSON' }
    }
  }
  return {
    err: '',
    payload: {
      name,
      baseUrl,
      model: list[0],
      models: list,
      apiKey,
      extraBody: chatForm.extraBody.trim(),
      thinkingMode: chatForm.thinkingMode,
    },
  }
}

async function testChat(specificModel?: string) {
  const isNew = chatView.value === 'create'
  const { err, payload } = validateChat(isNew)
  if (err || !payload) {
    MessagePlugin.warning(err)
    return
  }
  const targetModel = specificModel || payload.models[0]
  chatTest.state = 'testing'
  try {
    chatTest.result = await modelApi.test({
      ...payload,
      model: targetModel,
      id: isNew ? undefined : activeChatId.value ?? undefined,
    })
    chatTest.state = 'ok'
  } catch (e) {
    chatTest.error = (e as Error).message || '连接失败'
    chatTest.state = 'fail'
  }
}

async function saveChat() {
  const isNew = chatView.value === 'create'
  const { err, payload } = validateChat(isNew)
  if (err || !payload) {
    MessagePlugin.warning(err)
    return
  }
  chatSaving.value = true
  try {
    if (isNew) {
      const created = await modelApi.create(payload)
      await models.load()
      models.selectOption(created.id, created.models[0] ?? created.model)
      loadChatDetail(created)
      MessagePlugin.success(`已添加“${created.name}”`)
    } else if (activeChatId.value != null) {
      const updated = await modelApi.update(activeChatId.value, payload)
      await models.load()
      loadChatDetail(updated)
      MessagePlugin.success('已保存更改')
    }
    system.load().catch(() => {})
  } finally {
    chatSaving.value = false
  }
}

async function deleteChatProvider() {
  const cur = activeChatConfig.value
  if (!cur) return
  const ok = await confirm({
    header: '删除供应商配置',
    body: `将删除“${cur.name}”及其保存的 API Key。已有对话记录不受影响。`,
    confirmText: '删除',
    danger: true,
  })
  if (!ok) return
  await modelApi.remove(cur.id)
  await models.load()
  system.load().catch(() => {})
  MessagePlugin.success('已删除')
  if (models.list.length) loadChatDetail(models.list[0])
  else {
    activeChatId.value = null
    chatView.value = 'manage'
  }
}

// ============================================================
// 向量模型（Embedding：与对话模型一致的供应商体验 + 自动探测维度）
// ============================================================

const embView = ref<'manage' | 'pick' | 'form'>('manage')
const embEditingId = ref<number | null>(null)
const embProvider = ref<ProviderMeta>(EMBEDDING_PROVIDERS[0])
const embDevOpen = ref(false)
const embSaving = ref(false)
const embDiscoverLoading = ref(false)
const embDiscoverErr = ref('')
const embDiscovered = ref<string[]>([])
const embTest = reactive<{
  state: 'idle' | 'testing' | 'ok' | 'fail'
  result?: EmbeddingTestResult
  error?: string
}>({ state: 'idle' })

const embForm = reactive({
  name: '',
  baseUrl: '',
  model: '',
  dimension: '' as string | number,
  apiKey: '',
})

const editingEmb = computed(() => models.embeddings.find((e) => e.id === embEditingId.value) ?? null)

function startAddEmb() {
  embEditingId.value = null
  embView.value = 'pick'
  embTest.state = 'idle'
  embDiscoverErr.value = ''
}

function chooseEmbProvider(p: ProviderMeta) {
  embProvider.value = p
  embEditingId.value = null
  embView.value = 'form'
  Object.assign(embForm, {
    name: p.id === 'custom' ? '' : p.label,
    baseUrl: p.baseUrl,
    model: '',
    dimension: '',
    apiKey: '',
  })
  embDiscovered.value = []
  embDiscoverErr.value = ''
  embDevOpen.value = false
  embTest.state = 'idle'
}

function startEditEmb(e: UserEmbeddingModel) {
  embProvider.value = detectProvider(e.baseUrl)
  embEditingId.value = e.id
  embView.value = 'form'
  Object.assign(embForm, {
    name: e.name,
    baseUrl: e.baseUrl,
    model: e.model,
    dimension: e.dimension,
    apiKey: '',
  })
  embDiscovered.value = []
  embDiscoverErr.value = ''
  embDevOpen.value = false
  embTest.state = 'idle'
}

async function discoverEmbModels() {
  const baseUrl = embForm.baseUrl.trim()
  if (!baseUrl || !/^https?:\/\//.test(baseUrl)) {
    embDiscoverErr.value = '请先填写以 http:// 或 https:// 开头的接口地址'
    return
  }
  const rawKey = embForm.apiKey.trim()
  const isNew = embEditingId.value == null
  const apiKey = !rawKey && isNew && embProvider.value.optionalKey ? 'ollama' : rawKey
  if (isNew && !apiKey) {
    embDiscoverErr.value = '请先输入 API Key，再获取向量模型'
    return
  }
  embDiscoverLoading.value = true
  embDiscoverErr.value = ''
  try {
    const list = await embeddingApi.discover({
      id: embEditingId.value ?? undefined,
      baseUrl,
      apiKey: apiKey || undefined,
    })
    embDiscovered.value = list
    if (!list.length) embDiscoverErr.value = '接口未返回向量模型，请手动输入模型名称'
    else if (!embForm.model.trim()) embForm.model = list[0]
  } catch (e) {
    embDiscoverErr.value = (e as Error).message || '获取失败，请手动输入模型名称'
  } finally {
    embDiscoverLoading.value = false
  }
}

function parseDim(): number | null {
  const raw = String(embForm.dimension ?? '').trim()
  if (!raw) return null
  const n = Number(raw)
  return Number.isInteger(n) && n > 0 ? n : null
}

async function testEmb() {
  const baseUrl = embForm.baseUrl.trim()
  const model = embForm.model.trim()
  const isNew = embEditingId.value == null
  const rawKey = embForm.apiKey.trim()
  const apiKey = !rawKey && isNew && embProvider.value.optionalKey ? 'ollama' : rawKey
  if (!baseUrl || !/^https?:\/\//.test(baseUrl)) {
    MessagePlugin.warning('请填写有效的接口地址')
    return
  }
  if (!model) {
    MessagePlugin.warning('请选择或输入向量模型名称')
    return
  }
  if (isNew && !apiKey) {
    MessagePlugin.warning('请填写 API Key')
    return
  }
  embTest.state = 'testing'
  try {
    const res = await embeddingApi.test({
      id: embEditingId.value ?? undefined,
      baseUrl,
      model,
      dimension: parseDim(),
      apiKey: apiKey || undefined,
    })
    embTest.result = res
    embTest.state = 'ok'
    if (res.dimension) embForm.dimension = res.dimension
  } catch (e) {
    embTest.error = (e as Error).message || '连接失败'
    embTest.state = 'fail'
  }
}

async function saveEmb() {
  const isNew = embEditingId.value == null
  const baseUrl = embForm.baseUrl.trim()
  const model = embForm.model.trim()
  const rawKey = embForm.apiKey.trim()
  const apiKey = !rawKey && isNew && embProvider.value.optionalKey ? 'ollama' : rawKey
  const name = (embForm.name.trim() || (embProvider.value.id === 'custom' ? model : embProvider.value.label)).slice(0, 50)
  if (!baseUrl || !/^https?:\/\//.test(baseUrl)) {
    MessagePlugin.warning('请填写有效的接口地址')
    return
  }
  if (!model) {
    MessagePlugin.warning('请选择或输入向量模型名称')
    return
  }
  if (isNew && !apiKey) {
    MessagePlugin.warning('请填写 API Key')
    return
  }
  embSaving.value = true
  try {
    const payload = { name, baseUrl, model, dimension: parseDim(), apiKey: apiKey || undefined }
    if (isNew) {
      await embeddingApi.create({ ...payload, active: !models.embeddings.length })
      MessagePlugin.success('向量模型已保存')
    } else {
      await embeddingApi.update(embEditingId.value!, payload)
      MessagePlugin.success('已保存')
    }
    await Promise.all([models.loadEmbeddings(), system.load().catch(() => {})])
    embView.value = 'manage'
  } finally {
    embSaving.value = false
  }
}

async function activateEmb(e: UserEmbeddingModel) {
  if (e.active) return
  await embeddingApi.activate(e.id)
  await Promise.all([models.loadEmbeddings(), system.load().catch(() => {})])
  MessagePlugin.success(`已切换向量模型为“${e.model}”，已有知识库可在文档管理页一键重建索引`)
}

async function deleteEmb(e: UserEmbeddingModel) {
  const ok = await confirm({
    header: '删除向量模型',
    body: `将删除“${e.name}（${e.model}）”及其保存的 API Key。已建好的知识库数据不受影响。`,
    confirmText: '删除',
    danger: true,
  })
  if (!ok) return
  await embeddingApi.remove(e.id)
  await Promise.all([models.loadEmbeddings(), system.load().catch(() => {})])
  MessagePlugin.success('已删除')
}

// ---------- 初始化同步 ----------

async function syncAll() {
  await Promise.all([models.load().catch(() => {}), models.loadEmbeddings().catch(() => {})])
  if (models.list.length) {
    const cur = models.list.find((m) => m.id === activeChatId.value) ?? models.list[0]
    loadChatDetail(cur)
  } else {
    activeChatId.value = null
  }
}

onMounted(syncAll)

watch(section, () => {
  chatTest.state = 'idle'
  embTest.state = 'idle'
})

defineExpose({
  startAdd: () => (section.value === 'chat' ? startAddChatProvider() : startAddEmb()),
  section,
})
</script>

<template>
  <div class="model-hub">
    <!-- 顶部子分类切换：对话模型 / 向量模型 -->
    <div class="hub-bar">
      <div class="sub-seg" role="tablist">
        <button
          type="button"
          class="sub-tab"
          :class="{ active: section === 'chat' }"
          @click="section = 'chat'"
        >
          对话模型
          <span class="sub-count">{{ models.options.length }}</span>
        </button>
        <button
          type="button"
          class="sub-tab"
          :class="{ active: section === 'embedding' }"
          @click="section = 'embedding'"
        >
          向量模型
          <span class="sub-count">{{ models.embeddings.length }}</span>
        </button>
      </div>

      <t-button
        v-if="section === 'chat' && chatView === 'manage'"
        @click="startAddChatProvider"
      >
        <template #icon><AddIcon /></template>
        添加供应商
      </t-button>
      <t-button
        v-else-if="section === 'embedding' && embView === 'manage'"
        @click="startAddEmb"
      >
        <template #icon><AddIcon /></template>
        添加向量模型
      </t-button>
    </div>

    <!-- ==================== 1. 对话模型（ZCode 主从布局） ==================== -->
    <div v-if="section === 'chat'" class="hub-body">
      <!-- 1a. 选择供应商网格（参考 ZCode 添加供应商页） -->
      <div v-if="chatView === 'pick'" class="pick-view">
        <div class="sub-nav">
          <button type="button" class="back-btn" @click="chatView = 'manage'">
            <ChevronLeftIcon /><span>添加供应商</span>
          </button>
        </div>
        <div class="provider-grid">
          <button
            v-for="p in PROVIDERS"
            :key="p.id"
            type="button"
            class="provider-tile"
            @click="chooseChatProvider(p)"
          >
            <ProviderIcon :id="p.id" size="md" />
            <span class="tile-text">
              <span class="tile-name">{{ p.label }}</span>
              <span class="tile-desc">{{ p.desc }}</span>
            </span>
            <ChevronRightIcon class="tile-arrow" />
          </button>
        </div>
      </div>

      <!-- 1b. 新增供应商向导（面向通用用户极简 2 步 + 折叠开发者配置） -->
      <div v-else-if="chatView === 'create'" class="detail-scroll">
        <div class="sub-nav">
          <button type="button" class="back-btn" @click="chatView = 'pick'">
            <ChevronLeftIcon />
            <ProviderIcon :id="chatProvider.id" size="sm" />
            <span>{{ chatProvider.label }}</span>
          </button>
        </div>

        <div class="form-stack">
          <div v-if="chatProvider.id === 'custom'" class="grid-2">
            <div class="f-block">
              <label class="f-label">供应商名称</label>
              <t-input v-model="chatForm.name" :maxlength="50" placeholder="例如：中转 API" />
            </div>
            <div class="f-block">
              <label class="f-label">接口地址（Base URL）</label>
              <t-input v-model="chatForm.baseUrl" placeholder="https://.../v1" />
            </div>
          </div>

          <div class="f-block">
            <div class="f-label-row">
              <label class="f-label">
                API Key
                <span v-if="chatProvider.optionalKey" class="f-opt">（本机可留空）</span>
              </label>
              <a
                v-if="chatProvider.keyUrl"
                :href="chatProvider.keyUrl"
                target="_blank"
                rel="noopener noreferrer"
                class="ext-link"
              >
                获取 API Key <JumpIcon />
              </a>
            </div>
            <div class="inline-row" @mousedown.capture="preventSuffixBlur">
              <t-input
                v-model="chatForm.apiKey"
                type="password"
                autocomplete="off"
                class="flex-1"
                :placeholder="chatProvider.optionalKey ? '本机 Ollama 可留空' : '粘贴 API Key（加密保存）'"
                @enter="discoverChatModels"
              />
              <t-button variant="outline" :loading="chatDiscoverLoading" @click="discoverChatModels">
                <template #icon><RefreshIcon /></template>
                获取模型
              </t-button>
            </div>
            <div v-if="chatDiscoverErr" class="err-msg">{{ chatDiscoverErr }}</div>
          </div>

          <div class="f-block">
            <div class="f-label-row">
              <label class="f-label">启用模型 <span class="f-opt">（已选 {{ chatEnabled.length }}）</span></label>
            </div>

            <t-input
              v-if="chatRowModels.length > 6"
              v-model="chatFilter"
              clearable
              placeholder="筛选模型名称"
            >
              <template #prefix-icon><SearchIcon /></template>
            </t-input>

            <div v-if="chatRowModels.length" class="model-rows">
              <div v-for="mid in chatRowModels" :key="mid" class="model-row">
                <span class="mr-name" :title="mid">{{ mid }}</span>
                <span v-if="supportsThinking(mid)" class="mr-tag" :title="thinkingTooltip(mid)">思考模式</span>
                <t-switch
                  size="small"
                  :value="chatEnabled.includes(mid)"
                  @change="(v: unknown) => toggleChatModel(mid, Boolean(v))"
                />
              </div>
            </div>

            <div class="inline-row">
              <t-input
                v-model="chatManualInput"
                class="flex-1"
                placeholder="或手动输入模型名称回车添加"
                @enter="addManualChatModel"
              />
              <t-button variant="outline" :disabled="!chatManualInput.trim()" @click="addManualChatModel">
                添加
              </t-button>
            </div>
          </div>

          <!-- 开发者高级配置（默认折叠，降低普通用户心智负担） -->
          <div class="dev-wrap">
            <button type="button" class="dev-toggle" @click="chatDevOpen = !chatDevOpen">
              <ChevronRightIcon class="dev-arrow" :class="{ open: chatDevOpen }" />
              <span>开发者配置</span>
              <span class="dev-hint">自定义别名、代理地址、思考模式、附加 JSON</span>
            </button>
            <div class="acc" :class="{ open: chatDevOpen }">
              <div class="acc-inner">
                <div class="dev-box">
                  <div class="grid-2">
                    <div class="f-block">
                      <label class="f-label">显示名称</label>
                      <t-input v-model="chatForm.name" :maxlength="50" :placeholder="chatProvider.label" />
                    </div>
                    <div class="f-block">
                      <label class="f-label">思考模式策略</label>
                      <t-select v-model="chatForm.thinkingMode" :options="THINKING_OPTIONS" />
                    </div>
                  </div>
                  <div v-if="chatProvider.id !== 'custom'" class="f-block">
                    <label class="f-label">Base URL（代理 / 中转可覆盖）</label>
                    <t-input v-model="chatForm.baseUrl" placeholder="https://.../v1" />
                  </div>
                  <div class="f-block">
                    <label class="f-label">附加参数（extra_body JSON，可选）</label>
                    <t-textarea
                      v-model="chatForm.extraBody"
                      :autosize="{ minRows: 2, maxRows: 4 }"
                      placeholder='例如 {"temperature": 0.4}'
                    />
                  </div>
                </div>
              </div>
            </div>
          </div>

          <Transition name="fade">
            <div v-if="chatTest.state === 'ok'" class="test ok">
              <CheckCircleFilledIcon />连接成功：{{ chatTest.result?.model }}（{{ ((chatTest.result?.latencyMs ?? 0) / 1000).toFixed(1) }}s）
            </div>
            <div v-else-if="chatTest.state === 'fail'" class="test fail"><ErrorCircleFilledIcon />{{ chatTest.error }}</div>
          </Transition>

          <div class="ops-bar footer-bar">
            <t-button variant="outline" :loading="chatTest.state === 'testing'" @click="testChat()">测试连接</t-button>
            <span class="grow" />
            <t-button variant="text" @click="chatView = 'manage'">取消</t-button>
            <t-button :loading="chatSaving" @click="saveChat">保存并启用</t-button>
          </div>
        </div>
      </div>

      <!-- 1c. 主从管理视图（参考 ZCode 截图 2：左供应商列表 + 右侧就地配置与开关） -->
      <div v-else-if="models.list.length" class="master-detail">
        <aside class="provider-list">
          <button
            v-for="cfg in models.list"
            :key="cfg.id"
            type="button"
            class="pl-item"
            :class="{ active: activeChatId === cfg.id }"
            @click="loadChatDetail(cfg)"
          >
            <ProviderIcon :id="detectProvider(cfg.baseUrl).id" size="xs" />
            <span class="pl-name" :title="cfg.name">{{ cfg.name }}</span>
            <span class="pl-dot" />
          </button>
        </aside>

        <div v-if="activeChatConfig" class="detail-scroll detail-pane">
          <div class="detail-head">
            <div class="detail-title-wrap">
              <ProviderIcon :id="chatProvider.id" size="sm" />
              <div>
                <div class="detail-title">{{ activeChatConfig.name }}</div>
                <div class="detail-sub">已启用 {{ chatEnabled.length }} 个模型 · 密钥 {{ activeChatConfig.keyMask }}</div>
              </div>
            </div>
            <div class="detail-head-ops">
              <t-tooltip content="测试当前供应商连接">
                <t-button variant="text" size="small" :loading="chatTest.state === 'testing'" @click="testChat()">测试</t-button>
              </t-tooltip>
              <t-tooltip content="删除供应商">
                <t-button variant="text" shape="square" size="small" @click="deleteChatProvider"><Delete1Icon /></t-button>
              </t-tooltip>
            </div>
          </div>

          <div class="form-stack">
            <div class="f-block">
              <div class="f-label-row">
                <label class="f-label">API Key</label>
                <a
                  v-if="chatProvider.keyUrl"
                  :href="chatProvider.keyUrl"
                  target="_blank"
                  rel="noopener noreferrer"
                  class="ext-link"
                >
                  获取 API Key <JumpIcon />
                </a>
              </div>
              <div class="inline-row" @mousedown.capture="preventSuffixBlur">
                <t-input
                  v-model="chatForm.apiKey"
                  type="password"
                  autocomplete="off"
                  class="flex-1"
                  :placeholder="`已保存（${activeChatConfig.keyMask}），留空保持不变`"
                />
                <t-button variant="outline" :loading="chatDiscoverLoading" @click="discoverChatModels">
                  <template #icon><RefreshIcon /></template>
                  获取模型
                </t-button>
              </div>
              <div v-if="chatDiscoverErr" class="err-msg">{{ chatDiscoverErr }}</div>
            </div>

            <div class="f-block">
              <div class="f-label-row">
                <label class="f-label">模型列表</label>
                <span class="f-opt">开启后即可在对话中选用</span>
              </div>

              <t-input
                v-if="chatRowModels.length > 6"
                v-model="chatFilter"
                clearable
                placeholder="搜索模型"
              >
                <template #prefix-icon><SearchIcon /></template>
              </t-input>

              <div class="model-rows">
                <div v-for="mid in chatRowModels" :key="mid" class="model-row">
                  <span class="mr-name" :title="mid">{{ mid }}</span>
                  <span v-if="supportsThinking(mid)" class="mr-tag" :title="thinkingTooltip(mid)">思考模式</span>
                  <t-switch
                    size="small"
                    :value="chatEnabled.includes(mid)"
                    @change="(v: unknown) => toggleChatModel(mid, Boolean(v))"
                  />
                </div>
              </div>

              <div class="inline-row">
                <t-input
                  v-model="chatManualInput"
                  class="flex-1"
                  placeholder="手动添加模型名称后回车"
                  @enter="addManualChatModel"
                />
                <t-button variant="outline" :disabled="!chatManualInput.trim()" @click="addManualChatModel">
                  添加
                </t-button>
              </div>
            </div>

            <!-- 开发者专业配置折叠区 -->
            <div class="dev-wrap">
              <button type="button" class="dev-toggle" @click="chatDevOpen = !chatDevOpen">
                <ChevronRightIcon class="dev-arrow" :class="{ open: chatDevOpen }" />
                <span>开发者配置</span>
                <span class="dev-hint">Base URL、思考策略、附加参数</span>
              </button>
              <div class="acc" :class="{ open: chatDevOpen }">
                <div class="acc-inner">
                  <div class="dev-box">
                    <div class="grid-2">
                      <div class="f-block">
                        <label class="f-label">显示名称</label>
                        <t-input v-model="chatForm.name" :maxlength="50" />
                      </div>
                      <div class="f-block">
                        <label class="f-label">思考模式策略</label>
                        <t-select v-model="chatForm.thinkingMode" :options="THINKING_OPTIONS" />
                      </div>
                    </div>
                    <div class="f-block">
                      <label class="f-label">Base URL</label>
                      <t-input v-model="chatForm.baseUrl" placeholder="https://.../v1" />
                    </div>
                    <div class="f-block">
                      <label class="f-label">附加参数（extra_body JSON，可选）</label>
                      <t-textarea
                        v-model="chatForm.extraBody"
                        :autosize="{ minRows: 2, maxRows: 4 }"
                        placeholder='例如 {"temperature": 0.4}'
                      />
                    </div>
                  </div>
                </div>
              </div>
            </div>

            <Transition name="fade">
              <div v-if="chatTest.state === 'ok'" class="test ok">
                <CheckCircleFilledIcon />连接成功：{{ chatTest.result?.model }}（{{ ((chatTest.result?.latencyMs ?? 0) / 1000).toFixed(1) }}s）
              </div>
              <div v-else-if="chatTest.state === 'fail'" class="test fail"><ErrorCircleFilledIcon />{{ chatTest.error }}</div>
            </Transition>

            <Transition name="fade">
              <div v-if="chatDirty" class="ops-bar sticky">
                <span class="f-opt">有未保存的更改</span>
                <span class="grow" />
                <t-button variant="text" @click="loadChatDetail(activeChatConfig)">还原</t-button>
                <t-button :loading="chatSaving" @click="saveChat">保存更改</t-button>
              </div>
            </Transition>
          </div>
        </div>
      </div>

      <!-- 空态 -->
      <div v-else-if="models.loaded" class="empty-box">
        <div class="empty-title">还没有配置对话模型</div>
        <div class="empty-desc">选择一个供应商并输入 API Key，即可自动获取可用模型</div>
        <t-button @click="startAddChatProvider">
          <template #icon><AddIcon /></template>
          添加供应商
        </t-button>
      </div>
    </div>

    <!-- ==================== 2. 向量模型（Embedding） ==================== -->
    <div v-else class="hub-body">
      <!-- 2a. 选择向量模型供应商 -->
      <div v-if="embView === 'pick'" class="pick-view">
        <div class="sub-nav">
          <button type="button" class="back-btn" @click="embView = 'manage'">
            <ChevronLeftIcon /><span>选择向量模型供应商</span>
          </button>
        </div>
        <div class="provider-grid">
          <button
            v-for="p in EMBEDDING_PROVIDERS"
            :key="p.id"
            type="button"
            class="provider-tile"
            @click="chooseEmbProvider(p)"
          >
            <ProviderIcon :id="p.id" size="md" />
            <span class="tile-text">
              <span class="tile-name">{{ p.label }}</span>
              <span class="tile-desc">{{ p.desc }}</span>
            </span>
            <ChevronRightIcon class="tile-arrow" />
          </button>
        </div>
      </div>

      <!-- 2b. 新增 / 编辑向量模型 -->
      <div v-else-if="embView === 'form'" class="detail-scroll">
        <div class="sub-nav">
          <button type="button" class="back-btn" @click="embView = embEditingId ? 'manage' : 'pick'">
            <ChevronLeftIcon />
            <ProviderIcon :id="embProvider.id" size="sm" />
            <span>{{ embEditingId ? `编辑 ${editingEmb?.name}` : embProvider.label }}</span>
          </button>
        </div>

        <div class="form-stack">
          <div v-if="embProvider.id === 'custom'" class="grid-2">
            <div class="f-block">
              <label class="f-label">配置名称</label>
              <t-input v-model="embForm.name" :maxlength="50" placeholder="例如：自建向量服务" />
            </div>
            <div class="f-block">
              <label class="f-label">接口地址（Base URL）</label>
              <t-input v-model="embForm.baseUrl" placeholder="https://.../v1" />
            </div>
          </div>

          <div class="f-block">
            <div class="f-label-row">
              <label class="f-label">
                API Key
                <span v-if="embProvider.optionalKey" class="f-opt">（本机可留空）</span>
              </label>
              <a
                v-if="embProvider.keyUrl"
                :href="embProvider.keyUrl"
                target="_blank"
                rel="noopener noreferrer"
                class="ext-link"
              >
                获取 API Key <JumpIcon />
              </a>
            </div>
            <div class="inline-row" @mousedown.capture="preventSuffixBlur">
              <t-input
                v-model="embForm.apiKey"
                type="password"
                autocomplete="off"
                class="flex-1"
                :placeholder="
                  embEditingId
                    ? `已保存（${editingEmb?.keyMask}），留空保持不变`
                    : embProvider.optionalKey
                      ? '本机 Ollama 可留空'
                      : '粘贴 API Key（加密保存）'
                "
                @enter="discoverEmbModels"
              />
              <t-button variant="outline" :loading="embDiscoverLoading" @click="discoverEmbModels">
                <template #icon><RefreshIcon /></template>
                获取模型
              </t-button>
            </div>
            <div v-if="embDiscoverErr" class="err-msg">{{ embDiscoverErr }}</div>
          </div>

          <div class="f-block">
            <label class="f-label">向量模型名称</label>
            <t-input
              v-model="embForm.model"
              :maxlength="100"
              placeholder="点击上方获取模型选择，或直接输入（如 text-embedding-v4）"
            />
            <div v-if="embDiscovered.length" class="emb-chips">
              <button
                v-for="mid in embDiscovered"
                :key="mid"
                type="button"
                class="emb-chip"
                :class="{ active: embForm.model === mid }"
                @click="embForm.model = mid"
              >
                {{ mid }}
              </button>
            </div>
          </div>

          <!-- 开发者配置 -->
          <div class="dev-wrap">
            <button type="button" class="dev-toggle" @click="embDevOpen = !embDevOpen">
              <ChevronRightIcon class="dev-arrow" :class="{ open: embDevOpen }" />
              <span>开发者配置</span>
              <span class="dev-hint">显示名称、Base URL、向量维度（默认自动探测）</span>
            </button>
            <div class="acc" :class="{ open: embDevOpen }">
              <div class="acc-inner">
                <div class="dev-box">
                  <div class="grid-2">
                    <div class="f-block">
                      <label class="f-label">显示名称</label>
                      <t-input v-model="embForm.name" :maxlength="50" :placeholder="embProvider.label" />
                    </div>
                    <div class="f-block">
                      <label class="f-label">向量维度（留空自动探测）</label>
                      <t-input v-model="embForm.dimension" placeholder="例如 1024" />
                    </div>
                  </div>
                  <div v-if="embProvider.id !== 'custom'" class="f-block">
                    <label class="f-label">Base URL</label>
                    <t-input v-model="embForm.baseUrl" placeholder="https://.../v1" />
                  </div>
                </div>
              </div>
            </div>
          </div>

          <Transition name="fade">
            <div v-if="embTest.state === 'ok'" class="test ok">
              <CheckCircleFilledIcon />连接成功：{{ embTest.result?.model }} · 检测到 {{ embTest.result?.dimension }} 维（{{ ((embTest.result?.latencyMs ?? 0) / 1000).toFixed(1) }}s）
            </div>
            <div v-else-if="embTest.state === 'fail'" class="test fail"><ErrorCircleFilledIcon />{{ embTest.error }}</div>
          </Transition>

          <div class="ops-bar footer-bar">
            <t-button variant="outline" :loading="embTest.state === 'testing'" @click="testEmb">
              测试并识别维度
            </t-button>
            <span class="grow" />
            <t-button variant="text" @click="embView = 'manage'">取消</t-button>
            <t-button :loading="embSaving" @click="saveEmb">保存</t-button>
          </div>
        </div>
      </div>

      <!-- 2c. 已保存向量模型列表 -->
      <div v-else class="detail-scroll">
        <p class="emb-tip">
          知识库建立索引与语义检索将使用当前启用的向量模型；更换向量模型后，可在对应知识库的「文档管理」页一键重建索引。
        </p>

        <div v-if="models.embeddings.length" class="emb-list">
          <div
            v-for="e in models.embeddings"
            :key="e.id"
            class="emb-card"
            :class="{ current: e.active }"
            @click="activateEmb(e)"
          >
            <ProviderIcon :id="detectProvider(e.baseUrl).id" size="sm" />
            <div class="emb-body">
              <div class="emb-head">
                <span class="emb-name">{{ e.model }}</span>
                <t-tag v-if="e.active" size="small" theme="primary" variant="light">当前使用</t-tag>
                <t-tag size="small" variant="light">{{ e.dimension }} 维</t-tag>
              </div>
              <div class="emb-meta">{{ e.name }} · Key {{ e.keyMask }}</div>
            </div>
            <span class="emb-ops" @click.stop>
              <t-tooltip content="编辑">
                <t-button variant="text" shape="square" size="small" @click="startEditEmb(e)"><Edit1Icon /></t-button>
              </t-tooltip>
              <t-tooltip content="删除">
                <t-button variant="text" shape="square" size="small" @click="deleteEmb(e)"><Delete1Icon /></t-button>
              </t-tooltip>
            </span>
          </div>
        </div>

        <div v-else-if="models.embeddingsLoaded" class="empty-box">
          <div class="empty-title">还没有配置向量模型</div>
          <div class="empty-desc">知识库上传文档与语义检索前，需要先配置一个向量模型</div>
          <t-button @click="startAddEmb">
            <template #icon><AddIcon /></template>
            添加向量模型
          </t-button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.model-hub {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

.hub-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
  padding: 10px 20px;
  border-bottom: 1px solid var(--td-component-stroke);
}

.sub-seg {
  display: inline-flex;
  padding: 3px;
  border-radius: 999px;
  background: var(--td-bg-color-secondarycontainer);
  border: 1px solid var(--td-component-stroke);
}

.sub-tab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 14px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background var(--dur-fast), color var(--dur-fast), box-shadow var(--dur-fast);
}

.sub-tab.active {
  background: var(--td-bg-color-container);
  color: var(--td-text-color-primary);
  box-shadow: var(--td-shadow-1);
}

.sub-count {
  font-size: 11px;
  color: var(--td-text-color-placeholder);
  font-variant-numeric: tabular-nums;
}

.hub-body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

/* ZCode 风格左右主从 */
.master-detail {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 158px minmax(0, 1fr);
}

.provider-list {
  display: flex;
  flex-direction: column;
  gap: 3px;
  overflow-y: auto;
  padding: 12px 10px;
  border-right: 1px solid var(--td-component-stroke);
}

.pl-item {
  display: flex;
  align-items: center;
  gap: 9px;
  height: 38px;
  padding: 0 10px;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font: var(--td-font-body-small);
  font-weight: 500;
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast), color var(--dur-fast);
}

.pl-item:hover {
  background: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.pl-item.active {
  background: var(--td-bg-color-secondarycontainer);
  color: var(--td-text-color-primary);
}

.pl-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pl-dot {
  width: 6px;
  height: 6px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--td-success-color);
}

.detail-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 14px 20px 18px;
}

.detail-pane {
  padding: 14px 18px 18px;
}

.detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 12px;
  margin-bottom: 14px;
  border-bottom: 1px solid var(--td-component-stroke);
}

.detail-title-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.detail-title {
  font: var(--td-font-title-small);
  font-weight: 600;
}

.detail-sub {
  margin-top: 1px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.detail-head-ops {
  display: flex;
  align-items: center;
  gap: 2px;
  flex-shrink: 0;
}

/* 供应商网格（参考 ZCode 添加供应商） */
.pick-view {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px 20px 20px;
}

.sub-nav {
  margin-bottom: 12px;
}

.back-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px 4px 2px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--td-text-color-primary);
  font: var(--td-font-title-small);
  font-weight: 600;
  cursor: pointer;
  transition: background var(--dur-fast);
}

.back-btn:hover {
  background: var(--td-bg-color-container-hover);
}

.provider-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.provider-tile {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 14px;
  background: var(--td-bg-color-container);
  text-align: left;
  cursor: pointer;
  transition: border-color var(--dur-fast), background var(--dur-fast), transform var(--dur-fast) var(--ease-out);
}

.provider-tile:hover {
  border-color: var(--td-brand-color);
  background: var(--td-bg-color-container-hover);
  transform: translateY(-1px);
}

.tile-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.tile-name {
  font: var(--td-font-body-medium);
  font-weight: 500;
  color: var(--td-text-color-primary);
}

.tile-desc {
  margin-top: 1px;
  font-size: 12px;
  color: var(--td-text-color-placeholder);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tile-arrow {
  color: var(--td-text-color-placeholder);
  flex-shrink: 0;
}

/* 表单与模型行 */
.form-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.f-block {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.f-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.f-label {
  font-size: 13px;
  font-weight: 500;
  color: var(--td-text-color-primary);
}

.f-opt {
  font-size: 12px;
  font-weight: 400;
  color: var(--td-text-color-placeholder);
}

.ext-link {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 12px;
  color: var(--td-brand-color);
  text-decoration: none;
}

.ext-link:hover {
  text-decoration: underline;
}

.inline-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.flex-1 {
  flex: 1;
  min-width: 0;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.err-msg {
  font-size: 12px;
  color: var(--td-error-color);
}

/* ZCode 风格逐行模型开关列表 */
.model-rows {
  display: flex;
  flex-direction: column;
  max-height: 168px;
  overflow-y: auto;
  border: 1px solid var(--td-component-stroke);
  border-radius: 12px;
  padding: 4px;
  background: var(--td-bg-color-secondarycontainer);
}

.model-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  border-radius: 8px;
  transition: background var(--dur-fast);
}

.model-row:hover {
  background: var(--td-bg-color-container);
}

.mr-name {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  color: var(--td-text-color-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mr-tag {
  flex-shrink: 0;
  padding: 2px 7px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--td-brand-color) 8%, transparent);
  border: 1px solid color-mix(in srgb, var(--td-brand-color) 20%, transparent);
  color: var(--td-brand-color);
  font-size: 11px;
  font-weight: 500;
  line-height: 1.3;
}

/* 开发者配置折叠区 */
.dev-wrap {
  border-top: 1px solid var(--td-component-stroke);
  padding-top: 10px;
}

.dev-toggle {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 4px 0;
  border: none;
  background: transparent;
  color: var(--td-text-color-secondary);
  font: var(--td-font-body-small);
  font-weight: 500;
  text-align: left;
  cursor: pointer;
}

.dev-toggle:hover {
  color: var(--td-text-color-primary);
}

.dev-arrow {
  font-size: 14px;
  transition: transform var(--dur-fast) var(--ease-out);
}

.dev-arrow.open {
  transform: rotate(90deg);
}

.dev-hint {
  margin-left: 4px;
  font-weight: 400;
  color: var(--td-text-color-placeholder);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.acc {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition: grid-template-rows var(--dur) var(--ease-out), opacity var(--dur-fast) var(--ease-out);
}

.acc.open {
  grid-template-rows: 1fr;
  opacity: 1;
}

.acc-inner {
  overflow: hidden;
}

.dev-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 8px;
  padding: 12px;
  border-radius: 14px;
  background: var(--td-bg-color-secondarycontainer);
}

/* 向量模型卡片与快捷标签 */
.emb-tip {
  margin: 0 0 12px;
  font: var(--td-font-body-small);
  line-height: 1.65;
  color: var(--td-text-color-secondary);
}

.emb-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.emb-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 12px 12px 14px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 14px;
  cursor: pointer;
  transition: border-color var(--dur-fast), background var(--dur-fast);
}

.emb-card:hover {
  background: var(--td-bg-color-container-hover);
}

.emb-card.current {
  border-color: var(--td-brand-color);
  background: var(--td-brand-color-light);
}

.emb-body {
  flex: 1;
  min-width: 0;
}

.emb-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.emb-name {
  font-weight: 500;
}

.emb-meta {
  margin-top: 2px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.emb-ops {
  display: flex;
  flex-shrink: 0;
}

.emb-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding-top: 2px;
}

.emb-chip {
  height: 26px;
  padding: 0 10px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 8px;
  background: var(--td-bg-color-secondarycontainer);
  color: var(--td-text-color-secondary);
  font-size: 12px;
  cursor: pointer;
  transition: border-color var(--dur-fast), color var(--dur-fast), background var(--dur-fast);
}

.emb-chip.active {
  border-color: var(--td-brand-color);
  background: var(--td-brand-color-light);
  color: var(--td-brand-color);
  font-weight: 500;
}

/* 提示与操作栏 */
.test {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 9px 12px;
  border-radius: 12px;
  font: var(--td-font-body-small);
  line-height: 1.5;
}

.test.ok {
  background: var(--td-success-color-light);
  color: var(--td-success-color);
}

.test.fail {
  background: var(--td-error-color-light);
  color: var(--td-error-color);
}

.ops-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-top: 6px;
}

.ops-bar.footer-bar {
  margin-top: 4px;
  padding-top: 14px;
  border-top: 1px solid var(--td-component-stroke);
}

.ops-bar.sticky {
  padding: 10px 14px;
  border-radius: 12px;
  background: var(--td-bg-color-secondarycontainer);
}

.grow {
  flex: 1;
}

.empty-box {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 36px 20px;
  text-align: center;
}

.empty-title {
  font: var(--td-font-title-small);
  font-weight: 600;
}

.empty-desc {
  margin-bottom: 6px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

@media (max-width: 640px) {
  .master-detail,
  .provider-grid,
  .grid-2 {
    grid-template-columns: 1fr;
  }

  .provider-list {
    flex-direction: row;
    border-right: none;
    border-bottom: 1px solid var(--td-component-stroke);
  }
}
</style>
