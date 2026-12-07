<!-- 知识库切换器：位置和交互类似 ChatGPT 顶部的模型选择 -->
<script setup lang="ts">
import { computed, h, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { CheckIcon, ChevronDownIcon } from 'tdesign-icons-vue-next'
import { useWorkspaceStore } from '../stores/workspace'

const props = defineProps<{ kbId: number; name?: string }>()

const router = useRouter()
const ws = useWorkspaceStore()

onMounted(() => {
  if (!ws.kbs.length) ws.loadKbs().catch(() => {})
})

const options = computed(() => {
  const items = ws.kbs.map((k, i) => ({
    value: k.id,
    divider: i === ws.kbs.length - 1,
    content: () =>
      h('div', { class: 'opt' }, [
        h(CheckIcon, { class: ['opt-check', { hidden: k.id !== props.kbId }] }),
        h('div', { class: 'opt-body' }, [
          h('div', { class: 'opt-name' }, k.name),
          h('div', { class: 'opt-meta' }, k.docCount ? `${k.readyCount}/${k.docCount} 份文档可检索` : '暂无文档'),
        ]),
      ]),
  }))
  return [...items, { value: '__manage', content: '管理知识库' }]
})

function onPick(d: { value?: string | number }) {
  if (d.value === '__manage') router.push({ name: 'kbs' })
  else if (typeof d.value === 'number' && d.value !== props.kbId) {
    const kb = ws.kbs.find((k) => k.id === d.value)
    if (kb) ws.setCurrent({ id: kb.id, name: kb.name })
    router.push({ name: 'chat', params: { kbId: d.value } })
  }
}
</script>

<template>
  <t-dropdown
    :options="options"
    trigger="click"
    placement="bottom-left"
    :max-height="420"
    :min-column-width="240"
    :max-column-width="320"
    @click="onPick"
  >
    <t-button variant="text" class="picker">
      <span class="picker-name">{{ name ?? '选择知识库' }}</span>
      <ChevronDownIcon />
    </t-button>
  </t-dropdown>
</template>

<style scoped>
.picker {
  max-width: 100%;
  font: var(--td-font-title-medium);
  font-weight: 600;
}

.picker :deep(.t-button__text) {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}

.picker-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
