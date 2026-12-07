<!-- 左下角用户菜单：保留顶部账号卡片，精简重复入口 -->
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { LogoutIcon, MoreIcon, SettingIcon } from 'tdesign-icons-vue-next'
import { useAuthStore } from '../stores/auth'
import { useWorkspaceStore } from '../stores/workspace'
import { useSessionStore } from '../stores/sessions'
import { useUiStore } from '../stores/ui'

const router = useRouter()
const auth = useAuthStore()
const ws = useWorkspaceStore()
const sessions = useSessionStore()
const ui = useUiStore()

const open = ref(false)
const displayName = computed(() => auth.user?.nickname || auth.user?.username || '我')

watch(open, (v) => ui.setPeekLock('user-menu', v))
onBeforeUnmount(() => ui.setPeekLock('user-menu', false))

function go(action: 'settings' | 'logout') {
  open.value = false
  if (action === 'settings') {
    ui.openSettings('general')
  } else {
    auth.logout()
    ws.setCurrent(null)
    sessions.clear()
    router.replace({ name: 'login' })
  }
}
</script>

<template>
  <t-popup
    v-model:visible="open"
    trigger="click"
    placement="top-left"
    overlay-inner-class-name="user-menu-popup"
    :overlay-inner-style="{ width: '244px' }"
  >
    <button type="button" class="trigger" :class="{ active: open }">
      <t-avatar class="avatar">{{ displayName.slice(0, 1) }}</t-avatar>
      <span class="body">
        <span class="name">{{ displayName }}</span>
        <span class="sub">@{{ auth.user?.username }}</span>
      </span>
      <MoreIcon class="more" />
    </button>

    <template #content>
      <div class="menu">
        <div class="head">
          <t-avatar class="avatar" size="large">{{ displayName.slice(0, 1) }}</t-avatar>
          <div class="body">
            <div class="name">{{ displayName }}</div>
            <div class="sub">@{{ auth.user?.username }}</div>
          </div>
        </div>
        <div class="sep" />
        <button type="button" class="item" @click="go('settings')"><SettingIcon />设置</button>
        <div class="sep" />
        <button type="button" class="item danger" @click="go('logout')"><LogoutIcon />退出登录</button>
      </div>
    </template>
  </t-popup>
</template>

<style scoped>
.avatar {
  flex-shrink: 0;
  background: var(--td-brand-color);
  color: var(--td-text-color-anti);
}

.trigger {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 52px;
  padding: 0 10px;
  border: none;
  border-radius: 14px;
  background: transparent;
  color: var(--td-text-color-primary);
  font: var(--td-font-body-medium);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast);
}

.trigger:hover,
.trigger.active {
  background: var(--sidebar-item-hover);
}

.body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.name {
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.sub {
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.more {
  color: var(--td-text-color-placeholder);
}

.menu {
  padding: 6px;
}

.head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 10px 12px;
}

.sep {
  height: 1px;
  margin: 4px 8px;
  background: var(--td-component-stroke);
}

.item {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  height: 40px;
  padding: 0 12px;
  border: none;
  border-radius: 12px;
  background: transparent;
  color: var(--td-text-color-primary);
  font: var(--td-font-body-medium);
  text-align: left;
  cursor: pointer;
  transition: background var(--dur-fast), color var(--dur-fast);
}

.item:hover {
  background: var(--td-bg-color-container-hover);
}

.item :deep(.t-icon) {
  font-size: 18px;
  color: var(--td-text-color-secondary);
}

.item.danger:hover {
  color: var(--td-error-color);
}

.item.danger:hover :deep(.t-icon) {
  color: var(--td-error-color);
}
</style>

<style>
/* 弹出层渲染在 body 下，只能写全局样式 */
.user-menu-popup.t-popup__content {
  padding: 0;
  border-radius: 20px;
}
</style>
