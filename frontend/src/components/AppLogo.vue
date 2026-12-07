<script setup lang="ts">
import { useId } from 'vue'

defineProps<{ collapsed?: boolean }>()

const gradId = `citea-${useId()}`
</script>

<template>
  <span class="app-logo">
    <svg width="28" height="28" viewBox="0 0 32 32" aria-hidden="true">
      <defs>
        <linearGradient :id="gradId" x1="2" y1="2" x2="30" y2="30" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#2563eb" />
          <stop offset="100%" stop-color="#4f46e5" />
        </linearGradient>
      </defs>
      <rect width="32" height="32" rx="8" :fill="`url(#${gradId})`" />
      <path
        d="M21.2 11.1A7.6 7.6 0 1 0 21.2 20.9"
        fill="none"
        stroke="#ffffff"
        stroke-width="2.9"
        stroke-linecap="round"
      />
      <path
        d="M21.6 12.2c.35 1.85 1.15 2.65 3 3-1.85.35-2.65 1.15-3 3-.35-1.85-1.15-2.65-3-3 1.85-.35 2.65-1.15 3-3Z"
        fill="#ffffff"
      />
    </svg>
    <span v-if="!collapsed" class="app-logo-text">Citea</span>
  </span>
</template>

<style scoped>
.app-logo {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  color: var(--td-text-color-primary);
}

.app-logo svg {
  flex-shrink: 0;
}

.app-logo-text {
  font-size: 16.5px;
  font-weight: 700;
  letter-spacing: -0.025em;
  line-height: 1;
  white-space: nowrap;
}
</style>
