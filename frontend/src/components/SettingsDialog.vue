<!-- 设置弹窗：固定比例双栏布局，常规 / 模型（对话 + 向量） / 账号 / 关于 -->
<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import {
  CloseIcon,
  CpuIcon,
  DesktopIcon,
  InfoCircleIcon,
  ModeDarkIcon,
  ModeLightIcon,
  SettingIcon,
  UserIcon,
} from 'tdesign-icons-vue-next'
import { authApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { useModelStore } from '../stores/models'
import { useSessionStore } from '../stores/sessions'
import { useSystemStore } from '../stores/system'
import { useUiStore, type ThemeMode } from '../stores/ui'
import { useWorkspaceStore } from '../stores/workspace'
import { ACCEPT_TEXT } from '../utils/files'
import ModelSettingsPane from './ModelSettingsPane.vue'

const router = useRouter()
const ui = useUiStore()
const auth = useAuthStore()
const system = useSystemStore()
const models = useModelStore()
const ws = useWorkspaceStore()
const sessions = useSessionStore()

const tabs = [
  { value: 'general', label: '常规', icon: SettingIcon },
  { value: 'models', label: '模型', icon: CpuIcon },
  { value: 'account', label: '账号', icon: UserIcon },
  { value: 'about', label: '关于', icon: InfoCircleIcon },
] as const

const displayName = computed(() => auth.user?.nickname || auth.user?.username || '我')
const panelTitle = computed(() => tabs.find((t) => t.value === ui.settingsTab)?.label ?? '设置')

watch(
  () => ui.settingsOpen,
  (v) => {
    if (v) {
      nickEditing.value = false
      pwdOpen.value = false
      models.load().catch(() => {})
      models.loadEmbeddings().catch(() => {})
      system.load().catch(() => {})
    }
  },
)

watch(
  () => ui.settingsTab,
  () => {
    nickEditing.value = false
    pwdOpen.value = false
  },
)

// ---------- 常规 ----------

const THEMES: { value: ThemeMode; label: string; icon: typeof DesktopIcon }[] = [
  { value: 'system', label: '跟随系统', icon: DesktopIcon },
  { value: 'light', label: '浅色', icon: ModeLightIcon },
  { value: 'dark', label: '深色', icon: ModeDarkIcon },
]

// 主题分段滑块：参考思考强度滑块的丝滑滑动指示胶囊
const themeOptMap: Partial<Record<ThemeMode, HTMLElement | null>> = {}
const themeThumb = reactive({ left: 0, width: 0, ready: false, animate: false })

function setThemeOptEl(mode: ThemeMode, el: unknown) {
  themeOptMap[mode] = el instanceof HTMLElement ? el : null
  if (el && mode === ui.theme && !themeThumb.ready) {
    requestAnimationFrame(() => syncThemeThumb(false))
  }
}

function syncThemeThumb(animate = true) {
  nextTick(() => {
    const el = themeOptMap[ui.theme]
    if (!el || !el.offsetWidth) return
    themeThumb.animate = animate && themeThumb.ready
    themeThumb.left = el.offsetLeft
    themeThumb.width = el.offsetWidth
    themeThumb.ready = true
  })
}

watch(
  () => [ui.settingsOpen, ui.settingsTab] as const,
  ([open, tab]) => {
    if (open && tab === 'general') {
      themeThumb.ready = false
      nextTick(() => requestAnimationFrame(() => syncThemeThumb(false)))
    }
  },
  { immediate: true },
)

watch(
  () => ui.theme,
  () => syncThemeThumb(true),
)

const MODES = [
  { value: 'vector', label: '语义检索（推荐）' },
  { value: 'bm25', label: '关键词检索' },
  { value: 'none', label: '直接问答（不查资料）' },
]

// ---------- 账号：行内修改昵称 + 手风琴修改密码 ----------

const nickEditing = ref(false)
const nickValue = ref('')
const nickSaving = ref(false)

function startNickEdit() {
  nickValue.value = displayName.value
  nickEditing.value = true
  nextTick(() => {
    const el = document.querySelector<HTMLInputElement>('.nick-editor input')
    el?.focus()
    el?.select()
  })
}

async function saveNick() {
  const name = nickValue.value.trim()
  if (!name) {
    MessagePlugin.warning('昵称不能为空')
    return
  }
  if (name === displayName.value) {
    nickEditing.value = false
    return
  }
  nickSaving.value = true
  try {
    const updated = await authApi.updateProfile(name)
    auth.updateUser(updated)
    nickEditing.value = false
    MessagePlugin.success('昵称已更新')
  } finally {
    nickSaving.value = false
  }
}

const pwdOpen = ref(false)
const pwdSaving = ref(false)
const pwdForm = reactive({ current: '', next: '', confirm: '' })

function togglePwd() {
  pwdOpen.value = !pwdOpen.value
  if (pwdOpen.value) {
    Object.assign(pwdForm, { current: '', next: '', confirm: '' })
    nextTick(() => document.querySelector<HTMLInputElement>('.pwd-box input')?.focus())
  }
}

async function savePwd() {
  if (!pwdForm.current) {
    MessagePlugin.warning('请输入当前密码')
    return
  }
  if (pwdForm.next.length < 6 || pwdForm.next.length > 64) {
    MessagePlugin.warning('新密码长度需为 6-64 位')
    return
  }
  if (pwdForm.next !== pwdForm.confirm) {
    MessagePlugin.warning('两次输入的新密码不一致')
    return
  }
  pwdSaving.value = true
  try {
    await authApi.changePassword(pwdForm.current, pwdForm.next)
    pwdOpen.value = false
    Object.assign(pwdForm, { current: '', next: '', confirm: '' })
    MessagePlugin.success('密码已修改')
  } finally {
    pwdSaving.value = false
  }
}

function logout() {
  ui.settingsOpen = false
  auth.logout()
  ws.setCurrent(null)
  sessions.clear()
  router.replace({ name: 'login' })
}
</script>

<template>
  <t-dialog
    v-model:visible="ui.settingsOpen"
    :header="false"
    :footer="false"
    :close-btn="false"
    width="min(800px, 94vw)"
    placement="center"
    class="settings-dialog"
    destroy-on-close
  >
    <div class="settings">
      <nav class="nav">
        <div class="nav-title">设置</div>
        <button
          v-for="t in tabs"
          :key="t.value"
          type="button"
          class="nav-item"
          :class="{ active: ui.settingsTab === t.value }"
          @click="ui.settingsTab = t.value"
        >
          <component :is="t.icon" />{{ t.label }}
        </button>
      </nav>

      <section class="panel">
        <header class="panel-header">
          <h2>{{ panelTitle }}</h2>
          <t-button variant="text" shape="square" @click="ui.settingsOpen = false">
            <CloseIcon />
          </t-button>
        </header>

        <div class="panel-body" :class="{ flush: ui.settingsTab === 'models' }">
          <Transition name="fade" mode="out-in">
            <!-- 常规 -->
            <div v-if="ui.settingsTab === 'general'" key="general" class="pane">
              <div class="row">
                <div class="row-text">
                  <div class="row-title">主题外观</div>
                  <div class="row-desc">切换界面浅色、深色或跟随系统设置</div>
                </div>
                <div class="theme-seg" role="radiogroup" aria-label="主题外观">
                  <span
                    v-show="themeThumb.ready"
                    class="theme-thumb"
                    :class="{ animate: themeThumb.animate }"
                    :style="{
                      width: `${themeThumb.width}px`,
                      transform: `translate3d(${themeThumb.left}px, 0, 0)`,
                    }"
                    aria-hidden="true"
                  />
                  <button
                    v-for="opt in THEMES"
                    :key="opt.value"
                    :ref="(el) => setThemeOptEl(opt.value, el)"
                    type="button"
                    class="theme-opt"
                    :class="{ active: ui.theme === opt.value }"
                    @click="(e) => ui.setTheme(opt.value, e)"
                  >
                    <component :is="opt.icon" />
                    <span>{{ opt.label }}</span>
                  </button>
                </div>
              </div>

              <div class="row">
                <div class="row-text">
                  <div class="row-title">默认检索方式</div>
                  <div class="row-desc">新对话默认使用的检索方式，提问时可在输入框随时切换</div>
                </div>
                <t-select
                  v-model="ui.defaultMode"
                  :options="MODES"
                  class="ctrl"
                  :popup-props="{ overlayInnerStyle: { borderRadius: '14px' } }"
                />
              </div>

              <div class="row">
                <div class="row-text">
                  <div class="row-title">显示回答详情</div>
                  <div class="row-desc">在每条回答顶部展示回答耗时，并在下方展示使用的模型名称</div>
                </div>
                <t-switch v-model="ui.showMeta" />
              </div>
            </div>

            <!-- 模型（对话模型 + 向量模型） -->
            <ModelSettingsPane v-else-if="ui.settingsTab === 'models'" key="models" />

            <!-- 账号 -->
            <div v-else-if="ui.settingsTab === 'account'" key="account" class="pane">
              <div class="account-card">
                <t-avatar size="52px" class="account-avatar">{{ displayName.slice(0, 1) }}</t-avatar>
                <div class="account-info">
                  <Transition name="fade" mode="out-in">
                    <div v-if="nickEditing" key="edit" class="nick-editor">
                      <t-input
                        v-model="nickValue"
                        :maxlength="50"
                        placeholder="输入新昵称"
                        @enter="saveNick"
                        @keydown="(_v: unknown, { e }: { e: KeyboardEvent }) => e.key === 'Escape' && (nickEditing = false)"
                      />
                      <t-button :loading="nickSaving" @click="saveNick">保存</t-button>
                      <t-button variant="text" @click="nickEditing = false">取消</t-button>
                    </div>
                    <div v-else key="view">
                      <div class="account-name">{{ displayName }}</div>
                      <div class="row-desc">@{{ auth.user?.username }}</div>
                    </div>
                  </Transition>
                </div>
                <t-button v-if="!nickEditing" variant="outline" @click="startNickEdit">修改昵称</t-button>
              </div>

              <div class="row pwd-row">
                <div class="row-main">
                  <div class="row-text">
                    <div class="row-title">登录密码</div>
                    <div class="row-desc">验证当前密码后即可更新为新密码</div>
                  </div>
                  <t-button variant="outline" @click="togglePwd">
                    {{ pwdOpen ? '收起' : '修改密码' }}
                  </t-button>
                </div>

                <div class="accordion" :class="{ open: pwdOpen }">
                  <div class="accordion-inner">
                    <div class="pwd-box">
                      <t-input
                        v-model="pwdForm.current"
                        type="password"
                        autocomplete="current-password"
                        placeholder="当前密码"
                      />
                      <div class="pwd-grid">
                        <t-input
                          v-model="pwdForm.next"
                          type="password"
                          autocomplete="new-password"
                          placeholder="新密码（6-64 位）"
                        />
                        <t-input
                          v-model="pwdForm.confirm"
                          type="password"
                          autocomplete="new-password"
                          placeholder="确认新密码"
                          @enter="savePwd"
                        />
                      </div>
                      <div class="pwd-ops">
                        <t-button variant="text" @click="pwdOpen = false">取消</t-button>
                        <t-button :loading="pwdSaving" @click="savePwd">确认修改</t-button>
                      </div>
                    </div>
                  </div>
                </div>
              </div>

              <div class="row">
                <div class="row-text">
                  <div class="row-title">退出登录</div>
                  <div class="row-desc">退出后需要重新输入用户名和密码</div>
                </div>
                <t-button theme="danger" variant="outline" @click="logout">退出登录</t-button>
              </div>
            </div>

            <!-- 关于 -->
            <div v-else key="about" class="pane">
              <div class="row">
                <div class="row-title">当前对话模型</div>
                <div class="value">{{ models.selectedOption?.model ?? '未配置' }}</div>
              </div>
              <div class="row">
                <div class="row-title">当前向量模型</div>
                <div class="value">
                  <template v-if="models.activeEmbedding">
                    {{ models.activeEmbedding.model }} · {{ models.activeEmbedding.dimension }} 维
                  </template>
                  <template v-else-if="system.info?.embeddingModel">
                    {{ system.info.embeddingModel }} · {{ system.info.embeddingDim }} 维
                  </template>
                  <template v-else>未配置</template>
                </div>
              </div>
              <div class="row">
                <div class="row-title">支持的文档格式</div>
                <div class="value">{{ ACCEPT_TEXT }}</div>
              </div>
              <div class="row">
                <div class="row-title">单个文件上限</div>
                <div class="value">{{ system.info?.maxFileSizeMb ?? '—' }} MB</div>
              </div>
              <p class="intro about-note">
                Citea（溯语）— 有据可查的个人知识库问答助手。提问时，问题和检索到的资料片段会发送到所选模型服务商，请按需选择符合数据隐私要求的模型。
              </p>
            </div>
          </Transition>
        </div>
      </section>
    </div>
  </t-dialog>
</template>

<style scoped>
.settings {
  display: grid;
  grid-template-columns: 168px minmax(0, 1fr);
  height: min(560px, 84vh);
  overflow: hidden;
  border-radius: 24px;
  background: var(--td-bg-color-container);
}

/* 左侧分类：通顶通底浅灰区 */
.nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 18px 10px 14px;
  background: var(--sidebar-bg);
  border-right: 1px solid var(--td-component-stroke);
}

.nav-title {
  padding: 2px 12px 12px;
  font: var(--td-font-title-medium);
  font-weight: 600;
  color: var(--td-text-color-primary);
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 38px;
  padding: 0 12px;
  border: none;
  border-radius: 11px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font: var(--td-font-body-medium);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast), color var(--dur-fast);
}

.nav-item:hover {
  background: var(--sidebar-item-hover);
  color: var(--td-text-color-primary);
}

.nav-item.active {
  background: var(--sidebar-item-active);
  color: var(--td-text-color-primary);
  font-weight: 500;
}

.nav-item :deep(.t-icon) {
  font-size: 17px;
}

/* 右侧内容 */
.panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
  padding: 14px 16px 12px 24px;
  border-bottom: 1px solid var(--td-component-stroke);
}

.panel-header h2 {
  margin: 0;
  font: var(--td-font-title-medium);
  font-weight: 600;
}

.panel-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px 24px 20px;
}

.panel-body.flush {
  padding: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.intro {
  margin: 8px 0 14px;
  font: var(--td-font-body-small);
  line-height: 1.65;
  color: var(--td-text-color-secondary);
}

.about-note {
  margin-top: 14px;
  margin-bottom: 0;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-height: 54px;
  padding: 12px 0;
  border-bottom: 1px solid var(--td-component-stroke);
}

.pane > .row:last-child {
  border-bottom: none;
}

.row-text {
  min-width: 0;
}

.row-title {
  font: var(--td-font-body-medium);
  color: var(--td-text-color-primary);
}

.row-desc {
  margin-top: 2px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.ctrl {
  width: 200px;
  flex-shrink: 0;
}

.value {
  color: var(--td-text-color-secondary);
  text-align: right;
  font: var(--td-font-body-medium);
}

/* 主题分段切换：滑动胶囊指示器 + 全屏主题扩散过渡 */
.theme-seg {
  position: relative;
  display: inline-flex;
  padding: 3px;
  border-radius: 999px;
  background: var(--td-bg-color-secondarycontainer);
  border: 1px solid var(--td-component-stroke);
  flex-shrink: 0;
}

.theme-thumb {
  position: absolute;
  left: 0;
  top: 3px;
  height: 30px;
  border-radius: 999px;
  background: var(--td-bg-color-container);
  box-shadow: var(--td-shadow-1);
  pointer-events: none;
  will-change: transform, width;
}

.theme-thumb.animate {
  transition:
    transform 0.42s cubic-bezier(0.22, 1, 0.36, 1),
    width 0.42s cubic-bezier(0.22, 1, 0.36, 1),
    background-color 0.35s ease;
}

.theme-opt {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 30px;
  padding: 0 12px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: var(--td-text-color-secondary);
  font-size: 13px;
  cursor: pointer;
  transition: color 0.28s ease;
}

.theme-opt:hover {
  color: var(--td-text-color-primary);
}

.theme-opt.active {
  color: var(--td-text-color-primary);
  font-weight: 500;
}

.theme-opt :deep(.t-icon) {
  font-size: 14px;
}

/* 账号 */
.account-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 8px 0 16px;
  border-bottom: 1px solid var(--td-component-stroke);
}

.account-avatar {
  flex-shrink: 0;
  background: var(--td-brand-color);
  color: var(--td-text-color-anti);
  font-size: 20px;
}

.account-info {
  flex: 1;
  min-width: 0;
}

.account-name {
  font: var(--td-font-title-medium);
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.nick-editor {
  display: flex;
  align-items: center;
  gap: 6px;
}

.nick-editor :deep(.t-input__wrap) {
  flex: 1;
  max-width: 220px;
}

.pwd-row {
  flex-direction: column;
  align-items: stretch;
  gap: 0;
}

.row-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.accordion {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition: grid-template-rows var(--dur) var(--ease-out), opacity var(--dur-fast) var(--ease-out);
}

.accordion.open {
  grid-template-rows: 1fr;
  opacity: 1;
}

.accordion-inner {
  overflow: hidden;
}

.pwd-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 12px;
  padding: 14px;
  border-radius: 16px;
  background: var(--td-bg-color-secondarycontainer);
}

.pwd-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.pwd-ops {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
}

@media (max-width: 640px) {
  .settings {
    grid-template-columns: 1fr;
    grid-template-rows: auto minmax(0, 1fr);
    height: 82vh;
  }

  .nav {
    flex-direction: row;
    flex-wrap: wrap;
    align-items: center;
    padding: 10px 12px;
    border-right: none;
    border-bottom: 1px solid var(--td-component-stroke);
  }

  .nav-title {
    display: none;
  }

  .panel-header {
    padding: 12px 14px 10px 16px;
  }

  .panel-body {
    padding: 10px 16px 16px;
  }

  .row {
    flex-wrap: wrap;
  }

  .pwd-grid {
    grid-template-columns: 1fr;
  }

  .ctrl {
    width: 100%;
  }
}
</style>

<style>
/* 清零 Dialog 外层默认留白，让内部双栏通顶通底 */
.settings-dialog .t-dialog {
  padding: 0;
  overflow: hidden;
}

.settings-dialog .t-dialog__body {
  padding: 0;
  overflow: hidden;
}
</style>
