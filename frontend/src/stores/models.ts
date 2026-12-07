import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import {
  embeddingApi,
  modelApi,
  type ThinkingEffort,
  type ThinkingMode,
  type UserEmbeddingModel,
  type UserModel,
} from '../api'
import { useAuthStore } from './auth'

const KEY = 'kbqa_model_v2'
const EFFORT_KEY = 'kbqa_thinking_efforts'

/**
 * 统一的思考调节能力：
 * - none: 不支持思考（对话框隐藏思考强度选择器）
 * - optional: 支持开关与强度选择（不思考 / 低 / 中 / 高）
 * - always: 强制思考、不支持关闭（低 / 中 / 高）
 */
export type ThinkingCapability = 'none' | 'optional' | 'always'

export interface ModelOption {
  /** 唯一标识：`${configId}:${model}` */
  key: string
  configId: number
  configName: string
  model: string
  baseUrl: string
  extraBody?: string
  thinkingMode?: ThinkingMode
  capability: ThinkingCapability
}

/** 根据模型配置与名称/地址自动判断思考调节能力 */
export function resolveThinkingCapability(
  modelName?: string | null,
  _baseUrl?: string | null,
  extraBody?: string | null,
  configured?: ThinkingMode | null,
): ThinkingCapability {
  if (configured === 'none') return 'none'
  if (configured === 'always') return 'always'
  if (configured === 'levels' || configured === 'toggle') return 'optional'

  const m = (modelName || '').toLowerCase()
  const e = (extraBody || '').toLowerCase()

  // 强制开启推理且通常不支持关闭的模型
  if (/(deepseek-reasoner|deepseek-r1|\bqwq\b|\bqvq\b|\bo1\b|\bo3\b|\bo4(-mini)?\b|glm-z1)/.test(m)) {
    return 'always'
  }
  // 显式非思考变体（如 Qwen3 Instruct）
  if (/-instruct\b/.test(m) && !/thinking/.test(m)) {
    return 'none'
  }
  // 支持思考模式开关与强度调节的模型
  if (
    /(gpt-5|gpt-6|gemini-2\.5|gemini-3|claude-3\.7|claude-4|claude-(sonnet|opus|haiku)-4|kimi-k2|deepseek-v4|deepseek-v3\.[12]|deepseek-flash|glm-4\.[567]|glm-5|qwen3|qwen4|doubao-seed|minimax-m|thinking|reasoner)/.test(
      m,
    ) ||
    e.includes('"thinking"') ||
    e.includes('"enable_thinking"')
  ) {
    return 'optional'
  }
  return 'none'
}

export function optionKey(configId: number, model: string) {
  return `${configId}:${model}`
}

/**
 * 模型中心 Store：统一管理对话模型配置（含每模型思考强度）与向量（嵌入）模型配置。
 */
export const useModelStore = defineStore('models', () => {
  const auth = useAuthStore()
  const list = ref<UserModel[]>([])
  const loaded = ref(false)
  const embeddings = ref<UserEmbeddingModel[]>([])
  const embeddingsLoaded = ref(false)
  const selectedKey = ref<string | null>(readSelected())
  const efforts = ref<Record<string, ThinkingEffort>>(readEfforts())

  function readSelected(): string | null {
    try {
      const v = JSON.parse(localStorage.getItem(KEY) || 'null') as { uid: number; key: string | null } | null
      return v && v.uid === auth.user?.id ? v.key : null
    } catch {
      return null
    }
  }

  function readEfforts(): Record<string, ThinkingEffort> {
    try {
      const v = JSON.parse(localStorage.getItem(EFFORT_KEY) || '{}') as {
        uid?: number
        map?: Record<string, ThinkingEffort>
      }
      return v && v.uid === auth.user?.id && v.map ? v.map : {}
    } catch {
      return {}
    }
  }

  function saveEfforts() {
    try {
      localStorage.setItem(EFFORT_KEY, JSON.stringify({ uid: auth.user?.id, map: efforts.value }))
    } catch {
      /* 忽略 */
    }
  }

  function persistSelected(key: string | null) {
    selectedKey.value = key
    try {
      localStorage.setItem(KEY, JSON.stringify({ uid: auth.user?.id, key }))
    } catch {
      /* 无法持久化时仅本次有效 */
    }
  }

  /** 将所有已保存配置下启用的对话模型扁平化为可选列表 */
  const options = computed<ModelOption[]>(() => {
    const out: ModelOption[] = []
    for (const cfg of list.value) {
      const enabled = cfg.models?.length ? cfg.models : [cfg.model]
      for (const mid of enabled) {
        out.push({
          key: optionKey(cfg.id, mid),
          configId: cfg.id,
          configName: cfg.name,
          model: mid,
          baseUrl: cfg.baseUrl,
          extraBody: cfg.extraBody,
          thinkingMode: cfg.thinkingMode,
          capability: resolveThinkingCapability(mid, cfg.baseUrl, cfg.extraBody, cfg.thinkingMode),
        })
      }
    }
    return out
  })

  function selectKey(key: string | null) {
    persistSelected(key)
  }

  function selectOption(configId: number, model: string) {
    persistSelected(optionKey(configId, model))
  }

  async function load() {
    list.value = await modelApi.list()
    loaded.value = true
    const all = options.value
    if (!all.length) {
      persistSelected(null)
    } else if (!selectedKey.value || !all.some((o) => o.key === selectedKey.value)) {
      persistSelected(all[0].key)
    }
  }

  async function loadEmbeddings() {
    embeddings.value = await embeddingApi.list()
    embeddingsLoaded.value = true
  }

  /** 登录后按新账号重新读取 */
  function restore() {
    selectedKey.value = readSelected()
    efforts.value = readEfforts()
    list.value = []
    loaded.value = false
    embeddings.value = []
    embeddingsLoaded.value = false
  }

  const selectedOption = computed<ModelOption | null>(
    () => options.value.find((o) => o.key === selectedKey.value) ?? options.value[0] ?? null,
  )

  const activeEmbedding = computed<UserEmbeddingModel | null>(
    () => embeddings.value.find((e) => e.active) ?? embeddings.value[0] ?? null,
  )

  const currentEffortKey = computed(() => selectedOption.value?.key ?? 'default')

  function effortFor(opt: ModelOption | null): ThinkingEffort | null {
    if (!opt || opt.capability === 'none') return null
    const raw = efforts.value[opt.key]
    const normalized: ThinkingEffort | undefined = raw === 'on' ? 'medium' : raw
    if (opt.capability === 'always') {
      return normalized === 'low' || normalized === 'medium' || normalized === 'high' ? normalized : 'medium'
    }
    return normalized === 'off' || normalized === 'low' || normalized === 'medium' || normalized === 'high'
      ? normalized
      : 'off'
  }

  function setEffortFor(key: string, effort: ThinkingEffort) {
    efforts.value = { ...efforts.value, [key]: effort }
    saveEfforts()
  }

  const currentCapability = computed<ThinkingCapability>(
    () => selectedOption.value?.capability ?? 'none',
  )

  const currentEffort = computed<ThinkingEffort | null>(() => effortFor(selectedOption.value))

  function setEffort(effort: ThinkingEffort) {
    setEffortFor(currentEffortKey.value, effort)
  }

  return {
    list,
    loaded,
    embeddings,
    embeddingsLoaded,
    activeEmbedding,
    options,
    selectedKey,
    selectedOption,
    currentCapability,
    currentEffort,
    effortFor,
    setEffort,
    setEffortFor,
    selectKey,
    selectOption,
    load,
    loadEmbeddings,
    restore,
  }
})
