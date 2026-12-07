<!-- 还没有任何知识库时的首页：外观与对话页一致，输入框用来创建第一个知识库 -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import { ArrowUpIcon, BookIcon, ChatIcon, UploadIcon } from 'tdesign-icons-vue-next'
import { kbApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { useWorkspaceStore } from '../stores/workspace'
import { ACCEPT_TEXT } from '../utils/files'
import TopBar from '../components/TopBar.vue'

const router = useRouter()
const auth = useAuthStore()
const ws = useWorkspaceStore()

const name = ref('')
const creating = ref(false)
const input = ref<{ focus: () => void }>()
const displayName = computed(() => auth.user?.nickname || auth.user?.username || '')

const steps = [
  { icon: BookIcon, title: '新建知识库', desc: '按课程或主题建一个，比如“Java 课程笔记”' },
  { icon: UploadIcon, title: '放入笔记', desc: `支持 ${ACCEPT_TEXT}` },
  { icon: ChatIcon, title: '提问', desc: '回答只依据你的资料，并标注出处' },
]

async function create() {
  const n = name.value.trim()
  if (!n || creating.value) return
  creating.value = true
  try {
    const kb = await kbApi.create(n.slice(0, 100))
    ws.setCurrent({ id: kb.id, name: kb.name })
    await ws.loadKbs()
    MessagePlugin.success('知识库已创建，接下来放入笔记')
    router.replace({ name: 'chat', params: { kbId: kb.id } })
  } finally {
    creating.value = false
  }
}

onMounted(() => input.value?.focus())
</script>

<template>
  <div class="welcome">
    <TopBar><span class="title">Citea</span></TopBar>

    <div class="stage">
      <div class="greeting anim-rise">
        <h1>{{ displayName ? `${displayName}，你好` : '你好' }}</h1>
        <p>先建一个知识库，把笔记放进去，就可以基于它提问了</p>
      </div>

      <div class="steps">
        <div v-for="(s, i) in steps" :key="s.title" class="step anim-rise" :style="{ animationDelay: `${80 + i * 70}ms` }">
          <div class="step-icon"><component :is="s.icon" /></div>
          <div class="step-no">第 {{ i + 1 }} 步</div>
          <div class="step-title">{{ s.title }}</div>
          <div class="step-desc">{{ s.desc }}</div>
        </div>
      </div>

      <div class="composer anim-rise" style="animation-delay: 300ms">
        <t-input
          ref="input"
          v-model="name"
          size="large"
          borderless
          :maxlength="100"
          placeholder="给第一个知识库起个名字，例如：Java 课程笔记"
          @enter="create"
        />
        <t-button shape="circle" :loading="creating" :disabled="!name.trim()" @click="create">
          <ArrowUpIcon />
        </t-button>
      </div>
      <p class="hint">按 Enter 创建；以后可以在左侧“知识库”中管理多个知识库</p>
    </div>
  </div>
</template>

<style scoped>
.welcome {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.title {
  padding-left: 8px;
  font: var(--td-font-title-medium);
  font-weight: 600;
}

.stage {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  justify-content: center;
  width: 100%;
  max-width: 768px;
  margin: 0 auto;
  padding: 0 24px 64px;
}

.greeting {
  text-align: center;
}

.greeting h1 {
  margin: 0 0 10px;
  font: var(--td-font-headline-small);
  font-weight: 600;
}

.greeting p {
  margin: 0;
  color: var(--td-text-color-secondary);
}

.steps {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin: 32px 0 24px;
}

.step {
  padding: 16px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 16px;
  transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s;
}

.step:hover {
  border-color: var(--td-brand-color-focus);
  box-shadow: var(--td-shadow-1);
  transform: translateY(-2px);
}

.step-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  border-radius: 10px;
  background: var(--td-brand-color-light);
  color: var(--td-brand-color);
  font-size: 18px;
}

.step-no {
  margin-top: 12px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

.step-title {
  margin-top: 2px;
  font: var(--td-font-title-small);
  font-weight: 600;
}

.step-desc {
  margin-top: 4px;
  font: var(--td-font-body-small);
  color: var(--td-text-color-secondary);
  line-height: 1.6;
}

.composer {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 8px 8px 12px;
  border: 1px solid var(--td-component-border);
  border-radius: 28px;
  box-shadow: var(--td-shadow-1);
  transition: border-color 0.15s, box-shadow 0.15s;
}

.composer:focus-within {
  border-color: var(--td-brand-color-focus);
  box-shadow: var(--td-shadow-2);
}

.composer :deep(.t-input__wrap) {
  flex: 1;
}

.composer :deep(.t-input) {
  border: none;
  box-shadow: none;
  background: transparent;
}

.hint {
  margin: 10px 0 0;
  text-align: center;
  font: var(--td-font-body-small);
  color: var(--td-text-color-placeholder);
}

@media (max-width: 767px) {
  .stage {
    padding: 0 16px 32px;
  }

  .steps {
    grid-template-columns: 1fr;
  }
}
</style>
