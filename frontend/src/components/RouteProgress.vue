<!-- 页面顶部的细进度条 -->
<script setup lang="ts">
import { progress } from '../utils/progress'
</script>

<template>
  <div class="route-progress" :class="{ visible: progress.visible }" aria-hidden="true">
    <div class="bar" :style="{ width: `${progress.value}%` }" />
  </div>
</template>

<style scoped>
.route-progress {
  position: fixed;
  inset: 0 0 auto 0;
  z-index: 3000;
  height: 2px;
  pointer-events: none;
  opacity: 0;
  transition: opacity 0.25s;
}

.route-progress.visible {
  opacity: 1;
}

.bar {
  height: 100%;
  background: linear-gradient(90deg, var(--td-brand-color-6), var(--td-brand-color-4));
  box-shadow: 0 0 8px var(--td-brand-color-4);
  transition: width 0.2s ease-out;
}
</style>
