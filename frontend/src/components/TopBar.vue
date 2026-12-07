<!-- 页面顶栏：窄屏显示抽屉菜单按钮；宽屏侧边栏收起时显示展开按钮（悬停即可悬浮预览侧边栏） -->
<script setup lang="ts">
import { MenuIcon, MenuUnfoldIcon } from 'tdesign-icons-vue-next'
import { useUiStore } from '../stores/ui'

const ui = useUiStore()
</script>

<template>
  <header class="topbar">
    <t-button v-if="ui.narrow" variant="text" shape="square" @click="ui.toggleSidebar()">
      <MenuIcon />
    </t-button>
    <Transition v-else name="unfold-slot">
      <div v-if="ui.collapsed" class="unfold-wrap">
        <t-tooltip content="展开侧边栏" placement="bottom">
          <t-button
            variant="text"
            shape="square"
            class="unfold-btn"
            @mouseenter="ui.requestPeekOpen(100)"
            @mouseleave="ui.requestPeekClose(220)"
            @click="ui.toggleSidebar()"
          >
            <MenuUnfoldIcon />
          </t-button>
        </t-tooltip>
      </div>
    </Transition>
    <div class="topbar-main"><slot /></div>
    <div class="topbar-right"><slot name="right" /></div>
  </header>
</template>

<style scoped>
.topbar {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 56px;
  flex-shrink: 0;
  padding: 0 12px;
}

.unfold-wrap {
  display: inline-flex;
  align-items: center;
  width: 32px;
  overflow: hidden;
  flex-shrink: 0;
}

.unfold-slot-enter-active,
.unfold-slot-leave-active {
  transition:
    width 0.3s cubic-bezier(0.22, 1, 0.36, 1),
    opacity 0.24s ease;
}

.unfold-slot-enter-from,
.unfold-slot-leave-to {
  width: 0;
  opacity: 0;
}

.topbar-main {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 4px;
}
</style>
