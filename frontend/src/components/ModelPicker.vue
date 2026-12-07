<!-- 对话框模型与推理强度选择器：默认透明触发器 + 渐进光效与紫色加速粒子滑块 + 丝滑视图变形过渡 -->
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { CheckIcon, ChevronLeftIcon, ChevronRightIcon } from 'tdesign-icons-vue-next'
import { MessagePlugin } from 'tdesign-vue-next'
import type { ThinkingEffort } from '../api'
import { useModelStore, type ModelOption } from '../stores/models'

defineProps<{ disabled?: boolean }>()

const models = useModelStore()
const open = ref(false)
/** slider: 推理强度滑块页；list: 选择模型列表页 */
const view = ref<'slider' | 'list'>('slider')
const labelDir = ref<'up' | 'down'>('up')
const refreshing = ref(false)

const ALL_LEVELS: { value: ThinkingEffort; label: string; pill: string }[] = [
  { value: 'off', label: '不思考', pill: '' },
  { value: 'low', label: '低', pill: '低' },
  { value: 'medium', label: '中', pill: '中' },
  { value: 'high', label: '高', pill: '高' },
]

const levels = computed(() => {
  const cap = models.currentCapability
  if (cap === 'none') return []
  return cap === 'always' ? ALL_LEVELS.filter((l) => l.value !== 'off') : ALL_LEVELS
})

const hasThinking = computed(() => levels.value.length > 0)

const activeIdx = computed(() => {
  const cur = models.currentEffort
  const idx = levels.value.findIndex((l) => l.value === cur)
  return idx >= 0 ? idx : 0
})

const activeLevel = computed(() => levels.value[activeIdx.value] ?? null)

/** 强度视觉等级：off / low / medium / high（最高档触发紫色加速粒子） */
const tier = computed<'off' | 'low' | 'medium' | 'high'>(() => {
  const v = activeLevel.value?.value
  if (v === 'high') return 'high'
  if (v === 'medium') return 'medium'
  if (v === 'low') return 'low'
  return 'off'
})

const triggerModel = computed(() => models.selectedOption?.model ?? '未配置模型')
const triggerEffort = computed(() => activeLevel.value?.pill ?? '')

const duplicateModelNames = computed(() => {
  const counts = new Map<string, number>()
  for (const o of models.options) counts.set(o.model, (counts.get(o.model) ?? 0) + 1)
  return counts
})

/** 右上角刷新按钮：重新拉取模型配置与列表 */
async function onRefreshModels() {
  if (refreshing.value) return
  refreshing.value = true
  const minSpin = new Promise((r) => setTimeout(r, 620))
  try {
    await Promise.all([models.load(), minSpin])
  } catch {
    await minSpin
    MessagePlugin.error('刷新模型列表失败')
  } finally {
    refreshing.value = false
  }
}

// ---------- 平滑高度变形容器 ----------

const viewportHeight = ref<number | null>(null)
const sliderEl = ref<HTMLElement>()
const listEl = ref<HTMLElement>()

function syncViewportHeight() {
  nextTick(() => {
    const el = view.value === 'slider' ? sliderEl.value : listEl.value
    if (el) viewportHeight.value = el.offsetHeight
  })
}

watch(open, (v) => {
  if (v) {
    view.value = hasThinking.value ? 'slider' : 'list'
    viewportHeight.value = null
    syncViewportHeight()
    nextTick(() =>
      requestAnimationFrame(() => {
        measureTrack()
        syncParticleLoop()
      }),
    )
  } else {
    stopParticleLoop()
  }
})

watch(view, () => {
  syncViewportHeight()
  nextTick(() =>
    requestAnimationFrame(() => {
      measureTrack()
      syncParticleLoop()
    }),
  )
})

watch(tier, () => {
  nextTick(syncParticleLoop)
})

// ---------- 26px 胶囊分段滑块（点击丝滑过渡 + 拖拽连续跟手 + 松手柔和吸附） ----------

const trackEl = ref<HTMLElement>()
const trackWidth = ref(216)
const pointerActive = ref(false)
const isDragging = ref(false)
const dragRatio = ref<number | null>(null)
let pointerStartX = 0

const TRACK_H = 26
const THUMB_SIZE = 22
const THUMB_PAD = TRACK_H / 2 // 13px，保证圆钮在两端与胶囊圆角同心

function measureTrack() {
  const w = trackEl.value?.clientWidth
  if (w && w > 40) trackWidth.value = w
}

const snappedRatio = computed(() => {
  const n = levels.value.length
  return n > 1 ? activeIdx.value / (n - 1) : 0
})

/** 渲染用比例：连续拖拽时实时跟手，点击/松手后按停靠点丝滑过渡 */
const displayRatio = computed(() => (dragRatio.value !== null ? dragRatio.value : snappedRatio.value))

const usableSpan = computed(() => Math.max(1, trackWidth.value - TRACK_H))
const fillWidthPx = computed(() => TRACK_H + usableSpan.value * displayRatio.value)
const thumbLeftPx = computed(() => THUMB_PAD + usableSpan.value * displayRatio.value - THUMB_SIZE / 2)

function dotCenterPx(index: number) {
  const n = levels.value.length
  const r = n > 1 ? index / (n - 1) : 0
  return THUMB_PAD + usableSpan.value * r
}

function selectIndex(idx: number) {
  const clamped = Math.max(0, Math.min(levels.value.length - 1, idx))
  if (clamped === activeIdx.value) return
  labelDir.value = clamped > activeIdx.value ? 'up' : 'down'
  const lv = levels.value[clamped]
  if (lv) models.setEffort(lv.value)
}

function ratioFromClientX(clientX: number): number {
  const el = trackEl.value
  if (!el) return 0
  const rect = el.getBoundingClientRect()
  const usable = Math.max(1, rect.width - TRACK_H)
  return Math.max(0, Math.min(1, (clientX - rect.left - THUMB_PAD) / usable))
}

function onTrackPointerDown(e: PointerEvent) {
  const el = trackEl.value
  if (!el || levels.value.length <= 1) return
  measureTrack()
  pointerActive.value = true
  isDragging.value = false
  dragRatio.value = null
  pointerStartX = e.clientX
  el.setPointerCapture(e.pointerId)
  // 点击时不进入 dragging 状态，保留完整丝滑过渡曲线
  const r = ratioFromClientX(e.clientX)
  selectIndex(Math.round(r * (levels.value.length - 1)))
}

function onTrackPointerMove(e: PointerEvent) {
  if (!pointerActive.value || levels.value.length <= 1) return
  if (!isDragging.value && Math.abs(e.clientX - pointerStartX) >= 4) {
    isDragging.value = true
  }
  if (!isDragging.value) return
  const r = ratioFromClientX(e.clientX)
  dragRatio.value = r
  selectIndex(Math.round(r * (levels.value.length - 1)))
}

function onTrackPointerUp(e: PointerEvent) {
  if (!pointerActive.value) return
  pointerActive.value = false
  isDragging.value = false
  dragRatio.value = null
  if (trackEl.value?.hasPointerCapture(e.pointerId)) {
    trackEl.value.releasePointerCapture(e.pointerId)
  }
}

function onSliderKeydown(e: KeyboardEvent) {
  if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') {
    e.preventDefault()
    selectIndex(activeIdx.value - 1)
  } else if (e.key === 'ArrowRight' || e.key === 'ArrowUp') {
    e.preventDefault()
    selectIndex(activeIdx.value + 1)
  }
}

function pickModel(opt: ModelOption) {
  models.selectKey(opt.key)
  open.value = false
}

// ---------- 轨道内高分屏星光 / 紫色加速粒子特效（参考 Codex & obsidian-prism） ----------

interface WarpStar {
  x: number
  y: number
  speed: number
  len: number
  size: number
  alpha: number
  phase: number
  tint: string
}

const particleCanvas = ref<HTMLCanvasElement>()
const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
let particleRaf: number | undefined
let stars: WarpStar[] = []

function createStars(w: number, h: number, high: boolean): WarpStar[] {
  const count = high ? 30 : 12
  const palette = high
    ? ['#ffffff', '#f3e8ff', '#e9d5ff', '#d8b4fe', '#c084fc']
    : ['#ffffff', '#dbeafe', '#bfdbfe']
  return Array.from({ length: count }, () => ({
    x: Math.random() * w,
    y: 4 + Math.random() * Math.max(4, h - 8),
    speed: high ? 1.55 + Math.random() * 2.5 : 0.35 + Math.random() * 0.55,
    len: high ? 6 + Math.random() * 14 : 1.5 + Math.random() * 2.5,
    size: high ? 0.9 + Math.random() * 1.15 : 0.75 + Math.random() * 0.8,
    alpha: 0.35 + Math.random() * 0.65,
    phase: Math.random() * Math.PI * 2,
    tint: palette[Math.floor(Math.random() * palette.length)],
  }))
}

function stopParticleLoop() {
  if (particleRaf != null) {
    cancelAnimationFrame(particleRaf)
    particleRaf = undefined
  }
}

function syncParticleLoop() {
  stopParticleLoop()
  if (reduceMotion || !open.value || view.value !== 'slider') return
  if (tier.value !== 'medium' && tier.value !== 'high') {
    const cv = particleCanvas.value
    if (cv) cv.getContext('2d')?.clearRect(0, 0, cv.width, cv.height)
    return
  }
  const cv = particleCanvas.value
  if (!cv) return
  const w = Math.max(40, trackWidth.value)
  const h = TRACK_H
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  cv.width = Math.round(w * dpr)
  cv.height = Math.round(h * dpr)
  const ctx = cv.getContext('2d')
  if (!ctx) return
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)

  const isHigh = tier.value === 'high'
  stars = createStars(w, h, isHigh)

  const frame = (ts: number) => {
    ctx.clearRect(0, 0, w, h)
    for (const s of stars) {
      s.x += s.speed
      if (s.x - s.len > w + 4) {
        s.x = -s.len - Math.random() * 14
        s.y = 4 + Math.random() * Math.max(4, h - 8)
      }
      const twinkle = 0.65 + 0.35 * Math.sin(ts * (isHigh ? 0.01 : 0.004) + s.phase)
      const a = s.alpha * twinkle

      if (isHigh) {
        // 紫色超频星轨拖尾 + 亮星头
        const grad = ctx.createLinearGradient(s.x - s.len, s.y, s.x, s.y)
        grad.addColorStop(0, 'rgba(255, 255, 255, 0)')
        grad.addColorStop(1, s.tint)
        ctx.globalAlpha = a * 0.85
        ctx.strokeStyle = grad
        ctx.lineWidth = s.size
        ctx.lineCap = 'round'
        ctx.beginPath()
        ctx.moveTo(s.x - s.len, s.y)
        ctx.lineTo(s.x, s.y)
        ctx.stroke()
      }

      ctx.globalAlpha = a
      ctx.fillStyle = s.tint
      ctx.beginPath()
      ctx.arc(s.x, s.y, s.size * (isHigh ? 0.85 : 0.9), 0, Math.PI * 2)
      ctx.fill()
    }
    ctx.globalAlpha = 1
    particleRaf = requestAnimationFrame(frame)
  }

  particleRaf = requestAnimationFrame(frame)
}

onBeforeUnmount(stopParticleLoop)
</script>

<template>
  <t-popup
    v-model:visible="open"
    trigger="click"
    placement="top-right"
    :disabled="disabled"
    overlay-inner-class-name="codex-mp-popup"
  >
    <button
      type="button"
      class="cx-trigger"
      :class="{ open, 'is-high': tier === 'high' }"
      :disabled="disabled"
      :title="`当前模型：${triggerModel}`"
    >
      <Transition name="cx-fade-fast" mode="out-in">
        <span :key="triggerModel" class="cx-trigger-name">{{ triggerModel }}</span>
      </Transition>
      <Transition name="cx-pill-fade" mode="out-in">
        <span v-if="triggerEffort" :key="triggerEffort" class="cx-trigger-effort" :class="`tier-${tier}`">
          {{ triggerEffort }}
        </span>
      </Transition>
    </button>

    <template #content>
      <div
        class="cx-viewport"
        :style="viewportHeight != null ? { height: `${viewportHeight}px` } : undefined"
      >
        <Transition :name="view === 'list' ? 'cx-push' : 'cx-pop'">
          <!-- 视图 1：推理强度滑块卡片 -->
          <div v-if="view === 'slider' && hasThinking" key="slider" ref="sliderEl" class="cx-pane cx-slider-card">
            <div class="cx-slider-top">
              <span class="cx-top-spacer" aria-hidden="true" />

              <div class="cx-slider-center">
                <div class="cx-effort-slot">
                  <Transition :name="labelDir === 'up' ? 'cx-num-up' : 'cx-num-down'" mode="out-in">
                    <div :key="activeLevel?.value" class="cx-effort-title" :class="`tier-${tier}`">
                      {{ activeLevel?.label }}
                    </div>
                  </Transition>
                </div>
                <button type="button" class="cx-model-link" @click="view = 'list'">
                  <span class="cx-model-link-text">{{ triggerModel }}</span>
                  <ChevronRightIcon />
                </button>
              </div>

              <button
                type="button"
                class="cx-edge-icon"
                :class="{ spinning: refreshing }"
                :disabled="refreshing"
                title="刷新模型列表"
                @click="onRefreshModels"
              >
                <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M21 12a9 9 0 1 1-2.64-6.36" />
                  <path d="M21 3v6h-6" />
                </svg>
              </button>
            </div>

            <!-- 26px 胶囊分段滑块：点击丝滑滑行，拖拽实时跟手，最高档呈现紫色加速粒子特效 -->
            <div
              ref="trackEl"
              class="cx-track"
              :class="[`tier-${tier}`, { dragging: isDragging }]"
              :style="{ '--track-w': `${trackWidth}px` }"
              role="slider"
              tabindex="0"
              aria-label="思考强度"
              :aria-valuemin="0"
              :aria-valuemax="levels.length - 1"
              :aria-valuenow="activeIdx"
              :aria-valuetext="activeLevel?.label"
              @pointerdown="onTrackPointerDown"
              @pointermove="onTrackPointerMove"
              @pointerup="onTrackPointerUp"
              @pointercancel="onTrackPointerUp"
              @keydown="onSliderKeydown"
            >
              <!-- 多层叠加渐变（固定轨道宽随进度条平滑显露，opacity 交叉淡入淡出）+ 加速粒子画布 -->
              <div
                class="cx-fill"
                :class="`tier-${tier}`"
                :style="{ width: `${fillWidthPx}px` }"
              >
                <span class="cx-fill-layer layer-low" :class="{ active: tier === 'low' }" aria-hidden="true" />
                <span class="cx-fill-layer layer-medium" :class="{ active: tier === 'medium' }" aria-hidden="true" />
                <span class="cx-fill-layer layer-high" :class="{ active: tier === 'high' }" aria-hidden="true" />
                <canvas
                  ref="particleCanvas"
                  class="cx-particles"
                  :class="{ visible: tier === 'medium' || tier === 'high' }"
                  aria-hidden="true"
                />
                <span class="cx-shimmer" :class="{ active: tier === 'high' }" aria-hidden="true" />
              </div>

              <span
                v-for="(lv, i) in levels"
                :key="lv.value"
                class="cx-dot"
                :class="{ passed: i < activeIdx && tier !== 'off', current: i === activeIdx }"
                :style="{ left: `${dotCenterPx(i)}px` }"
              />

              <span
                class="cx-thumb"
                :class="`tier-${tier}`"
                :style="{ transform: `translate3d(${thumbLeftPx}px, -50%, 0)${isDragging ? ' scale(1.08)' : ''}` }"
              />
            </div>
          </div>

          <!-- 视图 2：选择模型列表（同宽 244px） -->
          <div v-else key="list" ref="listEl" class="cx-pane cx-list-card">
            <div class="cx-list-head">
              <button
                v-if="hasThinking"
                type="button"
                class="cx-back-btn"
                title="返回思考强度"
                @click="view = 'slider'"
              >
                <ChevronLeftIcon />
                <span>选择模型</span>
              </button>
              <span v-else class="cx-head-label">选择模型</span>
            </div>

            <div class="cx-list-body">
              <template v-if="models.options.length">
                <button
                  v-for="opt in models.options"
                  :key="opt.key"
                  type="button"
                  class="cx-model-item"
                  :class="{ selected: models.selectedOption?.key === opt.key }"
                  @click="pickModel(opt)"
                >
                  <span class="cx-item-text">
                    <span class="cx-item-name">{{ opt.model }}</span>
                    <span v-if="(duplicateModelNames.get(opt.model) ?? 0) > 1" class="cx-item-sub">
                      {{ opt.configName }}
                    </span>
                  </span>
                  <CheckIcon v-if="models.selectedOption?.key === opt.key" class="cx-item-check" />
                </button>
              </template>
              <div v-else class="cx-empty">请先在设置中配置对话模型</div>
            </div>
          </div>
        </Transition>
      </div>
    </template>
  </t-popup>
</template>

<style scoped>
/* 对话框底栏触发器：默认完全透明无底色，与左侧胶囊/圆钮统一 32px 高度与 13px 字号 */
.cx-trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 10px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font-size: 13px;
  font-weight: 500;
  line-height: 1;
  cursor: pointer;
  flex-shrink: 0;
  transition: background 0.2s var(--ease-out), color 0.2s var(--ease-out);
}

.cx-trigger:hover:not(:disabled),
.cx-trigger.open {
  background: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.cx-trigger:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.cx-trigger-name {
  max-width: 148px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cx-trigger-effort {
  color: var(--td-text-color-placeholder);
  font-weight: 500;
  transition: color 0.36s ease;
}

.cx-trigger-effort.tier-low,
.cx-trigger-effort.tier-medium {
  color: var(--td-brand-color);
}

.cx-trigger-effort.tier-high {
  color: #8b5cf6;
}

/* ---------- 统一宽度 + 丝滑高度变形视口 ---------- */
.cx-viewport {
  position: relative;
  width: 244px;
  overflow: hidden;
  user-select: none;
  transition: height 0.3s cubic-bezier(0.22, 1, 0.36, 1);
}

.cx-pane {
  width: 244px;
}

/* ---------- 视图 1：紧凑协调的推理滑块卡 ---------- */
.cx-slider-card {
  padding: 13px 14px 15px;
}

.cx-slider-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 4px;
  margin-bottom: 14px;
}

.cx-top-spacer {
  width: 26px;
  height: 26px;
  flex-shrink: 0;
}

.cx-edge-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--td-text-color-placeholder);
  cursor: pointer;
  transition: color 0.22s ease, background var(--dur-fast), transform 0.2s var(--ease-out);
}

.cx-edge-icon:hover:not(:disabled) {
  color: var(--td-text-color-primary);
  background: var(--td-bg-color-container-hover);
}

.cx-edge-icon:active:not(:disabled) {
  transform: scale(0.92);
}

.cx-edge-icon.spinning svg {
  animation: cx-refresh-spin 0.62s cubic-bezier(0.4, 0, 0.2, 1) infinite;
}

@keyframes cx-refresh-spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

.cx-slider-center {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
}

.cx-effort-slot {
  height: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}

.cx-effort-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 22px;
  color: var(--td-text-color-secondary);
  transition: color 0.42s ease, text-shadow 0.42s ease;
}

.cx-effort-title.tier-low {
  color: #2563eb;
}

.cx-effort-title.tier-medium {
  color: #4338ca;
}

:root[theme-mode='dark'] .cx-effort-title.tier-medium {
  color: #818cf8;
}

.cx-effort-title.tier-high {
  color: #8b5cf6;
  text-shadow: 0 0 14px rgba(139, 92, 246, 0.35);
}

.cx-model-link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  max-width: 100%;
  margin-top: 2px;
  padding: 2px 6px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font-size: 12.5px;
  cursor: pointer;
  transition: background var(--dur-fast), color var(--dur-fast);
}

.cx-model-link:hover {
  background: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.cx-model-link-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cx-model-link :deep(.t-icon) {
  font-size: 13px;
  flex-shrink: 0;
  opacity: 0.7;
}

/* ---------- 26px 胶囊分段轨道：丝滑滑行 + 渐进光效 ---------- */
.cx-track {
  position: relative;
  height: 26px;
  border-radius: 999px;
  background: var(--td-bg-color-secondarycontainer);
  cursor: pointer;
  touch-action: none;
  outline: none;
  transition: box-shadow 0.48s cubic-bezier(0.22, 1, 0.36, 1);
}

.cx-track.tier-high {
  box-shadow: 0 0 18px rgba(139, 92, 246, 0.32), 0 0 0 1px rgba(139, 92, 246, 0.25);
}

.cx-track:focus-visible {
  box-shadow: 0 0 0 2px var(--td-brand-color-focus);
}

.cx-fill {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  border-radius: 999px;
  overflow: hidden;
  background: color-mix(in srgb, var(--td-text-color-placeholder) 30%, transparent);
  will-change: width;
  transition:
    width 0.48s cubic-bezier(0.22, 1, 0.36, 1),
    box-shadow 0.48s ease;
}

.cx-fill.tier-medium {
  box-shadow: 0 0 10px rgba(79, 70, 229, 0.26);
}

.cx-fill.tier-high {
  box-shadow: inset 0 1px 1px rgba(255, 255, 255, 0.28);
}

/* 渐变层与粒子画布固定为完整轨道宽度，随进度条宽度平滑裁切显露，杜绝拉伸闪烁 */
.cx-fill-layer {
  position: absolute;
  left: 0;
  top: 0;
  width: var(--track-w, 216px);
  height: 100%;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.48s cubic-bezier(0.22, 1, 0.36, 1);
}

.cx-fill-layer.active {
  opacity: 1;
}

.cx-fill-layer.layer-low {
  background: linear-gradient(90deg, #60a5fa 0%, #2563eb 100%);
}

.cx-fill-layer.layer-medium {
  background: linear-gradient(90deg, #3b82f6 0%, #4f46e5 100%);
}

.cx-fill-layer.layer-high {
  background: linear-gradient(90deg, #4c1d95 0%, #7c3aed 48%, #a855f7 85%, #c084fc 100%);
}

.cx-particles {
  position: absolute;
  left: 0;
  top: 0;
  width: var(--track-w, 216px);
  height: 100%;
  display: block;
  pointer-events: none;
  opacity: 0;
  transition: opacity 0.45s ease;
}

.cx-particles.visible {
  opacity: 1;
}

/* 最高强度时的流光脉冲扫过 */
.cx-shimmer {
  position: absolute;
  left: 0;
  top: 0;
  width: var(--track-w, 216px);
  height: 100%;
  opacity: 0;
  background: linear-gradient(
    105deg,
    transparent 20%,
    rgba(255, 255, 255, 0.28) 50%,
    transparent 80%
  );
  background-size: 200% 100%;
  pointer-events: none;
  transition: opacity 0.48s ease;
}

.cx-shimmer.active {
  opacity: 1;
  animation: prism-sweep 1.8s linear infinite;
}

@keyframes prism-sweep {
  from { background-position: 160% 0; }
  to { background-position: -60% 0; }
}

.cx-dot {
  position: absolute;
  top: 50%;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: color-mix(in srgb, var(--td-text-color-placeholder) 55%, transparent);
  transform: translate(-50%, -50%);
  pointer-events: none;
  transition: background 0.36s ease, opacity 0.3s ease;
}

.cx-dot.passed {
  background: rgba(255, 255, 255, 0.65);
}

.cx-dot.current {
  opacity: 0;
}

.cx-thumb {
  position: absolute;
  left: 0;
  top: 50%;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: #ffffff;
  box-shadow: 0 1px 6px rgba(0, 0, 0, 0.16), 0 0 0 1px rgba(0, 0, 0, 0.04);
  pointer-events: none;
  will-change: transform;
  transition:
    transform 0.48s cubic-bezier(0.22, 1, 0.36, 1),
    box-shadow 0.48s ease;
}

.cx-thumb.tier-high {
  box-shadow: 0 0 12px rgba(192, 132, 252, 0.78), 0 1px 6px rgba(88, 28, 135, 0.35);
}

/* 仅在真实连续拖拽时实时跟手，松手或单次点击恢复 0.48s 丝滑缓动 */
.cx-track.dragging .cx-fill {
  transition: box-shadow 0.48s ease;
}

.cx-track.dragging .cx-thumb {
  transition: box-shadow 0.48s ease;
}

/* ---------- 视图 2：极简「选择模型」列表 ---------- */
.cx-list-card {
  padding: 8px 6px 6px;
}

.cx-list-head {
  padding: 0 6px 6px;
}

.cx-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 2px 6px 2px 2px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  cursor: pointer;
  transition: color var(--dur-fast), background var(--dur-fast);
}

.cx-back-btn:hover {
  color: var(--td-text-color-primary);
  background: var(--td-bg-color-container-hover);
}

.cx-back-btn :deep(.t-icon) {
  font-size: 14px;
}

.cx-head-label {
  display: inline-block;
  padding: 2px 6px;
  font-size: 12px;
  color: var(--td-text-color-placeholder);
}

.cx-list-body {
  display: flex;
  flex-direction: column;
  gap: 1px;
  max-height: 240px;
  overflow-y: auto;
}

.cx-model-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  min-height: 34px;
  padding: 6px 10px;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: var(--td-text-color-primary);
  font-size: 13.5px;
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast), transform var(--dur-fast) var(--ease-out);
}

.cx-model-item:hover {
  background: var(--td-bg-color-container-hover);
}

.cx-model-item:active {
  transform: scale(0.985);
}

.cx-model-item.selected {
  font-weight: 500;
}

.cx-item-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.cx-item-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cx-item-sub {
  font-size: 11px;
  color: var(--td-text-color-placeholder);
}

.cx-item-check {
  flex-shrink: 0;
  font-size: 15px;
  color: var(--td-text-color-primary);
}

.cx-empty {
  padding: 14px 10px;
  text-align: center;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

/* ---------- 全链路丝滑过渡动画 ---------- */
.cx-push-enter-active,
.cx-push-leave-active,
.cx-pop-enter-active,
.cx-pop-leave-active {
  transition:
    opacity 0.26s cubic-bezier(0.22, 1, 0.36, 1),
    transform 0.3s cubic-bezier(0.22, 1, 0.36, 1);
}

.cx-push-leave-active,
.cx-pop-leave-active {
  position: absolute;
  top: 0;
  left: 0;
}

.cx-push-enter-from {
  opacity: 0;
  transform: translateX(20px);
}

.cx-push-leave-to {
  opacity: 0;
  transform: translateX(-20px);
}

.cx-pop-enter-from {
  opacity: 0;
  transform: translateX(-20px);
}

.cx-pop-leave-to {
  opacity: 0;
  transform: translateX(20px);
}

.cx-num-up-enter-active,
.cx-num-up-leave-active,
.cx-num-down-enter-active,
.cx-num-down-leave-active {
  transition: opacity 0.2s ease, transform 0.26s cubic-bezier(0.22, 1, 0.36, 1);
}

.cx-num-up-enter-from {
  opacity: 0;
  transform: translateY(8px);
}

.cx-num-up-leave-to {
  opacity: 0;
  transform: translateY(-8px);
}

.cx-num-down-enter-from {
  opacity: 0;
  transform: translateY(-8px);
}

.cx-num-down-leave-to {
  opacity: 0;
  transform: translateY(8px);
}

.cx-fade-fast-enter-active,
.cx-fade-fast-leave-active {
  transition: opacity 0.18s ease, transform 0.2s var(--ease-out);
}

.cx-fade-fast-enter-from,
.cx-fade-fast-leave-to {
  opacity: 0;
  transform: translateY(2px);
}

.cx-pill-fade-enter-active,
.cx-pill-fade-leave-active {
  transition: opacity 0.2s ease, transform 0.22s var(--ease-out);
}

.cx-pill-fade-enter-from,
.cx-pill-fade-leave-to {
  opacity: 0;
  transform: scale(0.85);
}

@media (max-width: 767px) {
  .cx-trigger-name {
    max-width: 104px;
  }
}
</style>

<style>
.codex-mp-popup.t-popup__content {
  padding: 0;
  border-radius: 18px;
  transform-origin: bottom right;
}
</style>
