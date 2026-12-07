<!-- 登录页右侧视觉：回归 TDesign 一体式无缝构图，3D 磨砂玻璃知识层叠 + 光路脉冲 + 表单联动 -->
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { CheckIcon, LockOnIcon, SearchIcon } from 'tdesign-icons-vue-next'

const props = defineProps<{
  mode?: 'login' | 'register'
  activeField?: 'none' | 'username' | 'nickname' | 'password'
  pulseTick?: number
}>()

interface NoteCard {
  id: number
  tag: string
  accent: string
  accentSoft: string
  lines: number[]
  highlightRow: number
}

const CARDS: NoteCard[] = [
  { id: 1, tag: 'MD', accent: '#0052d9', accentSoft: 'rgba(0, 82, 217, 0.14)', lines: [78, 92, 64, 84, 52], highlightRow: 2 },
  { id: 2, tag: 'PDF', accent: '#00a870', accentSoft: 'rgba(0, 168, 112, 0.14)', lines: [68, 86, 94, 72, 58], highlightRow: 1 },
  { id: 3, tag: 'DOC', accent: '#e37318', accentSoft: 'rgba(227, 115, 24, 0.14)', lines: [84, 70, 88, 60, 76], highlightRow: 3 },
]

/** 当前置于最前排聚焦的笔记卡（1 / 2 / 3） */
const activeId = ref(1)
const hoverCite = ref<number | null>(null)
const scanning = ref(false)
const burstKey = ref(0)

const highlightedId = computed(() => hoverCite.value ?? activeId.value)
const activeCard = computed(() => CARDS.find((c) => c.id === highlightedId.value) ?? CARDS[0])

let scanTimer: number | undefined
let autoTimer: number | undefined
const hoverStage = ref(false)

function triggerScan() {
  scanning.value = false
  burstKey.value += 1
  clearTimeout(scanTimer)
  requestAnimationFrame(() => {
    scanning.value = true
    scanTimer = window.setTimeout(() => {
      scanning.value = false
    }, 950)
  })
}

function focusCard(id: number) {
  activeId.value = id
  triggerScan()
}

function cycleCard() {
  const next = (activeId.value % CARDS.length) + 1
  focusCard(next)
}

/** 计算每张卡在 3D 扇形队列中的层级位置（0 = 最前排，1 = 中排，2 = 后排） */
function slotOf(id: number) {
  const idx = CARDS.findIndex((c) => c.id === id)
  const activeIdx = CARDS.findIndex((c) => c.id === activeId.value)
  return (idx - activeIdx + CARDS.length) % CARDS.length
}

// 表单联动：切换登录/注册时洗牌，输入时触发柔和光路脉冲
watch(
  () => props.mode,
  () => cycleCard(),
)

watch(
  () => props.pulseTick,
  () => {
    burstKey.value += 1
  },
)

// ---------- 平滑 60fps 3D 鼠标视差与镜面高光跟随 ----------

const stageEl = ref<HTMLElement>()
const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches

let tx = 0
let ty = 0
let cx = 0
let cy = 0
let sx = 62
let sy = 38
let rafId: number | undefined

const motionStyle = ref({
  '--px': '0',
  '--py': '0',
  '--sx': '62%',
  '--sy': '38%',
})

function onMouseMove(e: MouseEvent) {
  if (reduceMotion || !stageEl.value) return
  const r = stageEl.value.getBoundingClientRect()
  const nx = ((e.clientX - r.left) / r.width) * 2 - 1
  const ny = ((e.clientY - r.top) / r.height) * 2 - 1
  tx = Math.max(-1, Math.min(1, nx))
  ty = Math.max(-1, Math.min(1, ny))
  sx = ((e.clientX - r.left) / r.width) * 100
  sy = ((e.clientY - r.top) / r.height) * 100
}

function onMouseEnter() {
  hoverStage.value = true
}

function onMouseLeave() {
  hoverStage.value = false
  tx = 0
  ty = 0
}

function tick() {
  cx += (tx - cx) * 0.085
  cy += (ty - cy) * 0.085
  motionStyle.value = {
    '--px': cx.toFixed(4),
    '--py': cy.toFixed(4),
    '--sx': `${sx.toFixed(1)}%`,
    '--sy': `${sy.toFixed(1)}%`,
  }
  rafId = requestAnimationFrame(tick)
}

onMounted(() => {
  if (!reduceMotion) {
    rafId = requestAnimationFrame(tick)
    autoTimer = window.setInterval(() => {
      if (!hoverStage.value && props.activeField === 'none') {
        cycleCard()
      }
    }, 5200)
  }
})

onBeforeUnmount(() => {
  clearTimeout(scanTimer)
  clearInterval(autoTimer)
  if (rafId != null) cancelAnimationFrame(rafId)
})
</script>

<template>
  <div
    ref="stageEl"
    class="art-canvas"
    :class="{
      'is-password': activeField === 'password',
      'is-engaged': activeField !== 'none',
    }"
    :style="motionStyle"
    @mousemove="onMouseMove"
    @mouseenter="onMouseEnter"
    @mouseleave="onMouseLeave"
  >
    <!-- 柔和无缝氛围光层（无网格、无硬边切割，自然融入左侧表单背景） -->
    <div class="aurora aurora-primary" aria-hidden="true" />
    <div class="aurora aurora-warm" aria-hidden="true" />
    <div class="aurora aurora-cursor" aria-hidden="true" />

    <!-- 3D 互动雕塑主体 -->
    <div class="sculpture">
      <!-- 后景优雅旋转轨道环 -->
      <svg class="orbits" viewBox="0 0 640 560" fill="none" aria-hidden="true">
        <defs>
          <linearGradient id="ring-grad-1" x1="0%" y1="0%" x2="100%" y2="100%">
            <stop offset="0%" stop-color="#0052d9" stop-opacity="0.22" />
            <stop offset="50%" stop-color="#699ef5" stop-opacity="0.06" />
            <stop offset="100%" stop-color="#0052d9" stop-opacity="0.18" />
          </linearGradient>
          <linearGradient id="ring-grad-2" x1="100%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stop-color="#00a870" stop-opacity="0.18" />
            <stop offset="100%" stop-color="#0052d9" stop-opacity="0.06" />
          </linearGradient>
          <linearGradient id="beam-grad" x1="0%" y1="50%" x2="100%" y2="50%">
            <stop offset="0%" :stop-color="activeCard.accent" stop-opacity="0.15" />
            <stop offset="55%" :stop-color="activeCard.accent" stop-opacity="0.85" />
            <stop offset="100%" :stop-color="activeCard.accent" stop-opacity="0.2" />
          </linearGradient>
        </defs>

        <ellipse class="orbit-ring r1" cx="330" cy="285" rx="242" ry="188" stroke="url(#ring-grad-1)" stroke-width="1.2" />
        <ellipse class="orbit-ring r2" cx="330" cy="285" rx="184" ry="222" stroke="url(#ring-grad-2)" stroke-width="1" stroke-dasharray="4 8" />

        <!-- 连接笔记卡与前景回答棱镜的动态光束曲线 -->
        <path
          class="filament base"
          d="M 255 278 C 318 278, 308 326, 366 326"
          stroke="url(#beam-grad)"
          stroke-width="2"
          stroke-linecap="round"
        />
        <path
          :key="burstKey"
          class="filament pulse"
          d="M 255 278 C 318 278, 308 326, 366 326"
          :stroke="activeCard.accent"
          stroke-width="2.6"
          stroke-linecap="round"
        />
      </svg>

      <!-- 中后层：三张可点击洗牌的 3D 扇形磨砂笔记卡 -->
      <div class="deck">
        <button
          v-for="card in CARDS"
          :key="card.id"
          type="button"
          class="glass-note"
          :class="[
            `slot-${slotOf(card.id)}`,
            { highlighted: highlightedId === card.id, scanning: scanning && highlightedId === card.id },
          ]"
          :style="{ '--card-accent': card.accent, '--card-soft': card.accentSoft }"
          :aria-label="`切换查看第 ${card.id} 份资料`"
          @click="focusCard(card.id)"
        >
          <span class="sheen" aria-hidden="true" />
          <span class="scan-beam" aria-hidden="true" />

          <div class="note-head">
            <span class="note-tag">{{ card.tag }}</span>
            <span class="note-index">0{{ card.id }}</span>
          </div>

          <div class="note-lines">
            <div
              v-for="(w, idx) in card.lines"
              :key="idx"
              class="note-line-wrap"
              :class="{ focus: idx === card.highlightRow }"
            >
              <span class="note-line" :style="{ width: `${w}%` }" />
              <span v-if="idx === card.highlightRow" class="note-line sub" style="width: 58%" />
            </div>
          </div>

          <div class="note-foot">
            <span class="foot-dot" />
            <span class="foot-bar" />
          </div>
        </button>
      </div>

      <!-- 前景核心：光学磨砂回答棱镜卡（含互动引用标号 1 / 2 / 3） -->
      <div
        class="glass-prism"
        :style="{ '--card-accent': activeCard.accent, '--card-soft': activeCard.accentSoft }"
        @click="cycleCard"
      >
        <span class="sheen" aria-hidden="true" />

        <div class="prism-top">
          <span class="prism-icon" :class="{ shield: activeField === 'password' }">
            <LockOnIcon v-if="activeField === 'password'" />
            <CheckIcon v-else />
          </span>
          <div class="prism-bars">
            <span class="p-bar title" />
            <span class="p-bar sub" />
          </div>
          <span class="prism-live" />
        </div>

        <div class="prism-body">
          <div class="p-row"><span class="p-line" style="width: 92%" /></div>
          <div class="p-row">
            <span class="p-line" style="width: 74%" />
            <button
              type="button"
              class="p-cite"
              :class="{ active: highlightedId === 1 }"
              @mouseenter="hoverCite = 1"
              @mouseleave="hoverCite = null"
              @click.stop="focusCard(1)"
            >
              1
            </button>
          </div>
          <div class="p-row"><span class="p-line" style="width: 86%" /></div>
          <div class="p-row">
            <span class="p-line" style="width: 54%" />
            <button
              type="button"
              class="p-cite"
              :class="{ active: highlightedId === 2 }"
              @mouseenter="hoverCite = 2"
              @mouseleave="hoverCite = null"
              @click.stop="focusCard(2)"
            >
              2
            </button>
            <button
              type="button"
              class="p-cite"
              :class="{ active: highlightedId === 3 }"
              @mouseenter="hoverCite = 3"
              @mouseleave="hoverCite = null"
              @click.stop="focusCard(3)"
            >
              3
            </button>
          </div>
        </div>
      </div>

      <!-- 前景悬浮光学检索球（点击可触发检索洗牌） -->
      <button
        type="button"
        class="lens-orb"
        :class="{ active: scanning || activeField === 'username' }"
        aria-label="触发检索动效"
        @click="cycleCard"
      >
        <span class="orb-ring" aria-hidden="true" />
        <SearchIcon />
      </button>

      <!-- 前景悬浮微装饰胶囊（高纵深视差） -->
      <div class="mini-pill pill-top" aria-hidden="true">
        <span class="mini-dot" />
        <span class="mini-bar" />
      </div>

      <div class="mini-pill pill-bottom" aria-hidden="true">
        <span class="mini-dot green" />
        <span class="mini-bar short" />
      </div>
    </div>
  </div>
</template>

<style scoped>
.art-canvas {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  perspective: 1200px;
  user-select: none;
  /* 左侧完全透明自然融入表单背景，向右柔和铺开，零割裂感 */
  background:
    radial-gradient(85% 92% at 72% 48%, rgba(226, 236, 255, 0.85) 0%, rgba(238, 244, 255, 0.45) 48%, transparent 82%);
}

:root[theme-mode='dark'] .art-canvas {
  background:
    radial-gradient(85% 92% at 72% 48%, rgba(28, 52, 118, 0.36) 0%, rgba(22, 34, 68, 0.16) 52%, transparent 84%);
}

/* 柔和有机光晕，彻底告别网格背景 */
.aurora {
  position: absolute;
  border-radius: 50%;
  pointer-events: none;
  filter: blur(76px);
  will-change: transform;
}

.aurora-primary {
  width: 480px;
  height: 480px;
  top: 8%;
  right: 4%;
  background: radial-gradient(circle, rgba(54, 110, 244, 0.24), transparent 70%);
  animation: aurora-a 14s ease-in-out infinite;
}

.aurora-warm {
  width: 380px;
  height: 380px;
  bottom: 4%;
  right: 26%;
  background: radial-gradient(circle, rgba(244, 174, 122, 0.2), transparent 70%);
  animation: aurora-b 16s ease-in-out infinite;
}

:root[theme-mode='dark'] .aurora-warm {
  background: radial-gradient(circle, rgba(0, 168, 112, 0.14), transparent 70%);
}

.aurora-cursor {
  width: 340px;
  height: 340px;
  left: var(--sx);
  top: var(--sy);
  transform: translate(-50%, -50%);
  background: radial-gradient(circle, rgba(79, 124, 247, 0.2), transparent 68%);
  filter: blur(56px);
  transition: opacity 0.35s ease;
}

@keyframes aurora-a {
  0%, 100% { transform: translate(0, 0) scale(1); }
  50% { transform: translate(-30px, 24px) scale(1.09); }
}

@keyframes aurora-b {
  0%, 100% { transform: translate(0, 0) scale(1); }
  50% { transform: translate(28px, -22px) scale(1.07); }
}

/* ---------- 3D 雕塑舞台 ---------- */
.sculpture {
  position: relative;
  width: min(620px, 92%);
  height: 520px;
  margin-left: 6%;
  transform-style: preserve-3d;
  transform:
    rotateY(calc(var(--px) * 7deg))
    rotateX(calc(var(--py) * -5.5deg));
  will-change: transform;
}

/* 轨道环与贝塞尔光路 */
.orbits {
  position: absolute;
  inset: -20px;
  width: calc(100% + 40px);
  height: calc(100% + 40px);
  pointer-events: none;
  transform: translateZ(-40px);
}

.orbit-ring {
  transform-origin: 330px 285px;
}

.orbit-ring.r1 {
  animation: slow-spin 42s linear infinite;
}

.orbit-ring.r2 {
  animation: slow-spin-rev 54s linear infinite;
}

@keyframes slow-spin {
  to { transform: rotate(360deg); }
}

@keyframes slow-spin-rev {
  to { transform: rotate(-360deg); }
}

.filament.base {
  opacity: 0.55;
  stroke-dasharray: 5 7;
  animation: dash-flow 2.8s linear infinite;
}

@keyframes dash-flow {
  to { stroke-dashoffset: -24; }
}

.filament.pulse {
  stroke-dasharray: 42 220;
  stroke-dashoffset: 42;
  filter: drop-shadow(0 0 6px currentColor);
  animation: beam-shoot 0.95s cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

@keyframes beam-shoot {
  0% { stroke-dashoffset: 42; opacity: 0; }
  20% { opacity: 1; }
  100% { stroke-dashoffset: -210; opacity: 0; }
}

/* 通用玻璃镜面反光 */
.sheen {
  position: absolute;
  inset: 0;
  border-radius: inherit;
  pointer-events: none;
  background: radial-gradient(
    260px circle at var(--sx) var(--sy),
    rgba(255, 255, 255, 0.55),
    transparent 62%
  );
  opacity: 0.7;
}

:root[theme-mode='dark'] .sheen {
  background: radial-gradient(
    260px circle at var(--sx) var(--sy),
    rgba(255, 255, 255, 0.14),
    transparent 62%
  );
}

/* ---------- 扇形 3D 层叠磨砂笔记卡 ---------- */
.deck {
  position: absolute;
  left: 58px;
  top: 96px;
  width: 236px;
  height: 300px;
  transform-style: preserve-3d;
}

.glass-note {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  padding: 20px;
  border-radius: 22px;
  border: 1px solid rgba(255, 255, 255, 0.85);
  background: rgba(255, 255, 255, 0.78);
  backdrop-filter: blur(20px);
  box-shadow:
    0 20px 44px rgba(13, 42, 118, 0.1),
    0 1px 2px rgba(15, 23, 42, 0.04);
  display: flex;
  flex-direction: column;
  text-align: left;
  cursor: pointer;
  overflow: hidden;
  transition:
    transform 0.55s cubic-bezier(0.22, 1, 0.36, 1),
    opacity 0.45s ease,
    box-shadow 0.45s ease,
    border-color 0.3s ease;
}

:root[theme-mode='dark'] .glass-note {
  background: rgba(30, 34, 46, 0.78);
  border-color: rgba(255, 255, 255, 0.1);
  box-shadow: 0 22px 48px rgba(0, 0, 0, 0.42);
}

/* 三张卡的 3D 扇形排布（点击任意卡片顺滑洗牌） */
.glass-note.slot-0 {
  z-index: 3;
  opacity: 1;
  transform:
    translate3d(calc(var(--px) * -8px), calc(var(--py) * -6px), 34px)
    rotate(-4deg);
}

.glass-note.slot-0:hover {
  transform:
    translate3d(calc(var(--px) * -8px), calc(var(--py) * -6px - 6px), 46px)
    rotate(-2.5deg);
}

.glass-note.slot-1 {
  z-index: 2;
  opacity: 0.9;
  transform:
    translate3d(calc(-26px + var(--px) * -4px), calc(-18px + var(--py) * -3px), 4px)
    rotate(-11deg)
    scale(0.95);
}

.glass-note.slot-1:hover {
  transform:
    translate3d(calc(-34px + var(--px) * -4px), calc(-26px + var(--py) * -3px), 16px)
    rotate(-12.5deg)
    scale(0.97);
}

.glass-note.slot-2 {
  z-index: 1;
  opacity: 0.76;
  transform:
    translate3d(calc(22px + var(--px) * -2px), calc(-32px + var(--py) * -2px), -26px)
    rotate(5deg)
    scale(0.9);
}

.glass-note.slot-2:hover {
  transform:
    translate3d(calc(30px + var(--px) * -2px), calc(-40px + var(--py) * -2px), -14px)
    rotate(7deg)
    scale(0.92);
}

.glass-note.highlighted {
  border-color: color-mix(in srgb, var(--card-accent) 42%, rgba(255, 255, 255, 0.85));
  box-shadow:
    0 24px 52px color-mix(in srgb, var(--card-accent) 18%, rgba(13, 42, 118, 0.08)),
    0 0 0 1px color-mix(in srgb, var(--card-accent) 18%, transparent);
}

/* 检索扫描光束 */
.scan-beam {
  position: absolute;
  left: 0;
  right: 0;
  height: 44px;
  top: -50px;
  background: linear-gradient(
    180deg,
    transparent 0%,
    color-mix(in srgb, var(--card-accent) 22%, transparent) 50%,
    transparent 100%
  );
  pointer-events: none;
  opacity: 0;
}

.glass-note.scanning .scan-beam {
  animation: scan-sweep 0.9s cubic-bezier(0.22, 1, 0.36, 1);
}

@keyframes scan-sweep {
  0% { top: -44px; opacity: 0; }
  20% { opacity: 1; }
  80% { opacity: 0.9; }
  100% { top: 100%; opacity: 0; }
}

.note-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 18px;
}

.note-tag {
  padding: 3px 9px;
  border-radius: 999px;
  background: var(--card-soft);
  color: var(--card-accent);
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
}

.note-index {
  font-size: 11px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  color: var(--td-text-color-placeholder);
}

.note-lines {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.note-line-wrap {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 2px 0;
  border-radius: 10px;
  transition: background 0.35s ease, padding 0.35s ease;
}

.note-line-wrap.focus {
  padding: 9px 10px;
  margin: 2px -8px;
  background: var(--card-soft);
}

.note-line {
  display: block;
  height: 8px;
  border-radius: 999px;
  background: rgba(148, 163, 198, 0.34);
  transition: background 0.35s ease;
}

:root[theme-mode='dark'] .note-line {
  background: rgba(148, 163, 198, 0.22);
}

.note-line-wrap.focus .note-line {
  background: var(--card-accent);
  opacity: 0.85;
}

.note-line-wrap.focus .note-line.sub {
  opacity: 0.42;
  height: 6px;
}

.note-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: 12px;
  border-top: 1px solid rgba(148, 163, 198, 0.16);
}

.foot-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--card-accent);
  opacity: 0.75;
}

.foot-bar {
  width: 64px;
  height: 6px;
  border-radius: 999px;
  background: rgba(148, 163, 198, 0.28);
}

/* ---------- 前景光学磨砂核心棱镜卡 ---------- */
.glass-prism {
  position: absolute;
  right: 26px;
  top: 214px;
  width: 288px;
  padding: 20px 22px 22px;
  border-radius: 24px;
  border: 1px solid rgba(255, 255, 255, 0.92);
  background: rgba(255, 255, 255, 0.88);
  backdrop-filter: blur(24px);
  box-shadow:
    0 26px 56px rgba(11, 46, 134, 0.13),
    0 2px 6px rgba(15, 23, 42, 0.04);
  cursor: pointer;
  overflow: hidden;
  transform: translate3d(calc(var(--px) * -15px), calc(var(--py) * -11px), 70px);
  transition: box-shadow 0.35s ease, border-color 0.35s ease;
}

:root[theme-mode='dark'] .glass-prism {
  background: rgba(28, 32, 44, 0.88);
  border-color: rgba(255, 255, 255, 0.12);
  box-shadow: 0 28px 60px rgba(0, 0, 0, 0.48);
}

.art-canvas.is-password .glass-prism {
  border-color: color-mix(in srgb, var(--td-brand-color) 45%, transparent);
  box-shadow:
    0 26px 56px rgba(0, 82, 217, 0.18),
    0 0 0 4px var(--td-brand-color-light);
}

.prism-top {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
}

.prism-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: 12px;
  background: var(--card-soft);
  color: var(--card-accent);
  font-size: 17px;
  transition: background 0.3s ease, color 0.3s ease, transform 0.3s var(--ease-out);
}

.prism-icon.shield {
  background: var(--td-brand-color);
  color: #fff;
  transform: scale(1.06);
}

.prism-bars {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.p-bar {
  display: block;
  border-radius: 999px;
}

.p-bar.title {
  width: 96px;
  height: 9px;
  background: rgba(52, 68, 102, 0.55);
}

.p-bar.sub {
  width: 62px;
  height: 6px;
  background: rgba(148, 163, 198, 0.35);
}

:root[theme-mode='dark'] .p-bar.title {
  background: rgba(220, 230, 255, 0.55);
}

.prism-live {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--card-accent);
  box-shadow: 0 0 0 4px var(--card-soft);
  transition: background 0.3s ease, box-shadow 0.3s ease;
}

.prism-body {
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.p-row {
  display: flex;
  align-items: center;
  gap: 7px;
}

.p-line {
  display: block;
  height: 9px;
  border-radius: 999px;
  background: rgba(148, 163, 198, 0.32);
}

:root[theme-mode='dark'] .p-line {
  background: rgba(148, 163, 198, 0.22);
}

.p-cite {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 18px;
  padding: 0;
  border: none;
  border-radius: 6px;
  background: var(--td-brand-color-light);
  color: var(--td-brand-color);
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  transition:
    background 0.2s ease,
    color 0.2s ease,
    transform 0.2s var(--ease-out);
}

.p-cite:hover,
.p-cite.active {
  background: var(--card-accent);
  color: #fff;
  transform: translateY(-1px) scale(1.1);
}

/* ---------- 前景悬浮光学检索球 ---------- */
.lens-orb {
  position: absolute;
  right: 74px;
  bottom: 34px;
  width: 68px;
  height: 68px;
  border: none;
  border-radius: 50%;
  background: linear-gradient(135deg, #4b7cf8 0%, #0052d9 100%);
  color: #fff;
  font-size: 26px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  box-shadow:
    0 18px 36px rgba(0, 82, 217, 0.32),
    inset 0 1px 2px rgba(255, 255, 255, 0.45);
  transform: translate3d(calc(var(--px) * -22px), calc(var(--py) * -16px), 96px);
  transition: transform 0.3s var(--ease-out), box-shadow 0.3s ease;
}

.lens-orb:hover {
  box-shadow:
    0 22px 44px rgba(0, 82, 217, 0.42),
    inset 0 1px 2px rgba(255, 255, 255, 0.6);
}

.lens-orb:active {
  scale: 0.93;
}

.orb-ring {
  position: absolute;
  inset: -6px;
  border-radius: 50%;
  border: 1.5px solid rgba(0, 82, 217, 0.26);
  opacity: 0;
  transition: opacity 0.3s ease;
}

.lens-orb:hover .orb-ring,
.lens-orb.active .orb-ring {
  opacity: 1;
  animation: orb-ripple 1.6s ease-out infinite;
}

@keyframes orb-ripple {
  0% { transform: scale(0.95); opacity: 0.7; }
  100% { transform: scale(1.36); opacity: 0; }
}

/* ---------- 前景高纵深微装饰 ---------- */
.mini-pill {
  position: absolute;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.82);
  backdrop-filter: blur(14px);
  border: 1px solid rgba(255, 255, 255, 0.9);
  box-shadow: 0 14px 32px rgba(15, 34, 88, 0.08);
  pointer-events: none;
}

:root[theme-mode='dark'] .mini-pill {
  background: rgba(34, 38, 50, 0.8);
  border-color: rgba(255, 255, 255, 0.1);
}

.pill-top {
  right: 76px;
  top: 94px;
  transform: translate3d(calc(var(--px) * -18px), calc(var(--py) * -14px), 84px);
  animation: gentle-bob 6s ease-in-out infinite;
}

.pill-bottom {
  left: 72px;
  bottom: 52px;
  transform: translate3d(calc(var(--px) * -14px), calc(var(--py) * -10px), 62px);
  animation: gentle-bob 7.2s ease-in-out -2.4s infinite;
}

@keyframes gentle-bob {
  50% { margin-top: -8px; }
}

.mini-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #0052d9;
}

.mini-dot.green {
  background: #00a870;
}

.mini-bar {
  width: 44px;
  height: 7px;
  border-radius: 999px;
  background: rgba(148, 163, 198, 0.38);
}

.mini-bar.short {
  width: 30px;
}
</style>
