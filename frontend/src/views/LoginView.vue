<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin, type FormInstanceFunctions, type FormRule } from 'tdesign-vue-next'
import { HelpCircleIcon, LockOnIcon, UserIcon } from 'tdesign-icons-vue-next'
import { authApi } from '../api'
import { useAuthStore } from '../stores/auth'
import { useWorkspaceStore } from '../stores/workspace'
import { useModelStore } from '../stores/models'
import AppLogo from '../components/AppLogo.vue'
import LoginIllustration from '../components/LoginIllustration.vue'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const ws = useWorkspaceStore()
const models = useModelStore()

const mode = ref<'login' | 'register'>('login')
const loading = ref(false)
const activeField = ref<'none' | 'username' | 'nickname' | 'password'>('none')
const pulseTick = ref(0)
const form = ref<FormInstanceFunctions>()
const data = reactive({ username: '', password: '', nickname: '' })

const rules: Record<string, FormRule[]> = {
  username: [
    { required: true, message: '请输入用户名', type: 'error' },
    { pattern: /^[A-Za-z0-9_]{3,50}$/, message: '用户名为 3-50 位字母、数字或下划线', type: 'error' },
  ],
  password: [
    { required: true, message: '请输入密码', type: 'error' },
    { min: 6, max: 64, message: '密码长度为 6-64 位', type: 'error' },
  ],
}

function switchMode() {
  mode.value = mode.value === 'login' ? 'register' : 'login'
  form.value?.clearValidate()
}

async function onSubmit({ validateResult }: { validateResult: boolean | object }) {
  if (validateResult !== true) return
  loading.value = true
  try {
    const resp =
      mode.value === 'login'
        ? await authApi.login(data.username, data.password)
        : await authApi.register(data.username, data.password, data.nickname || undefined)
    auth.setLogin(resp)
    ws.restore()
    models.restore()
    MessagePlugin.success(mode.value === 'login' ? '登录成功' : '注册成功，已自动登录')
    router.replace((route.query.redirect as string) || '/')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login">
    <header class="login-header">
      <AppLogo />
      <t-tooltip content="上传自己的笔记和文档，用自然语言提问，回答附带出处" placement="bottom-right">
        <t-button variant="text" shape="square"><template #icon><HelpCircleIcon /></template></t-button>
      </t-tooltip>
    </header>

    <div class="login-art">
      <LoginIllustration :mode="mode" :active-field="activeField" :pulse-tick="pulseTick" />
    </div>

    <main class="login-panel" @input="pulseTick++">
      <div class="title anim-rise">
        <h1>{{ mode === 'login' ? '登录到' : '创建账号' }}</h1>
        <h1 class="brand-line">Citea <span class="brand-cn">溯语</span></h1>
        <p class="sub">
          <template v-if="mode === 'login'">没有账号吗？</template>
          <template v-else>已有账号？</template>
          <t-link theme="primary" hover="color" @click="switchMode">
            {{ mode === 'login' ? '注册新账号' : '返回登录' }}
          </t-link>
        </p>
      </div>

      <t-form
        ref="form"
        :data="data"
        :rules="rules"
        label-width="0"
        class="form anim-rise"
        style="animation-delay: 90ms"
        @submit="onSubmit"
      >
        <t-form-item name="username">
          <t-input
            v-model="data.username"
            size="large"
            placeholder="请输入用户名"
            clearable
            autocomplete="username"
            @focus="activeField = 'username'"
            @blur="activeField = 'none'"
          >
            <template #prefix-icon><UserIcon /></template>
          </t-input>
        </t-form-item>
        <t-form-item v-if="mode === 'register'" name="nickname">
          <t-input
            v-model="data.nickname"
            size="large"
            placeholder="昵称（可选）"
            :maxlength="50"
            clearable
            @focus="activeField = 'nickname'"
            @blur="activeField = 'none'"
          >
            <template #prefix-icon><UserIcon /></template>
          </t-input>
        </t-form-item>
        <t-form-item name="password">
          <t-input
            v-model="data.password"
            size="large"
            type="password"
            placeholder="请输入密码"
            clearable
            :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
            @focus="activeField = 'password'"
            @blur="activeField = 'none'"
          >
            <template #prefix-icon><LockOnIcon /></template>
          </t-input>
        </t-form-item>
        <t-form-item class="submit">
          <t-button block size="large" type="submit" :loading="loading">
            {{ mode === 'login' ? '登录' : '注册并登录' }}
          </t-button>
        </t-form-item>
      </t-form>

      <p class="hint muted anim-rise" style="animation-delay: 180ms">基于检索增强生成：回答只依据你上传的资料，并标注出处</p>
    </main>

    <footer class="login-footer">Copyright © 2026 Citea · 溯语</footer>
  </div>
</template>

<style scoped>
.login {
  position: relative;
  height: 100%;
  min-height: 600px;
  overflow: hidden;
  background: var(--td-bg-color-container);
}

.login-header {
  position: absolute;
  inset: 0 0 auto 0;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 64px;
  padding: 0 28px;
  pointer-events: none;
}

.login-header > * {
  pointer-events: auto;
}

.login-art {
  animation: art-in 0.7s var(--ease-out) both;
  position: absolute;
  top: 0;
  right: 0;
  bottom: 0;
  width: 66%;
}

.login-panel {
  position: absolute;
  top: 50%;
  left: 8%;
  z-index: 2;
  width: 368px;
  transform: translateY(-52%);
}

.title h1 {
  margin: 0;
  font: var(--td-font-headline-medium);
  font-weight: 600;
  color: var(--td-text-color-primary);
}

.brand-line {
  display: flex;
  align-items: baseline;
  gap: 8px;
  letter-spacing: -0.02em;
}

.brand-cn {
  font-size: 16px;
  font-weight: 500;
  letter-spacing: 0.02em;
  color: var(--td-text-color-secondary);
}

.sub {
  margin: 12px 0 0;
  color: var(--td-text-color-secondary);
  font: var(--td-font-body-medium);
}

.form {
  margin-top: 48px;
}

.submit {
  margin-top: 40px;
}

.hint {
  margin-top: 16px;
}

.login-footer {
  position: absolute;
  left: 7%;
  bottom: 28px;
  color: var(--td-text-color-placeholder);
  font: var(--td-font-body-small);
}

@keyframes art-in {
  from {
    opacity: 0;
    transform: translateY(14px) scale(0.985);
  }
}

@media (max-width: 1024px) {
  .login-art {
    display: none;
  }

  .login-panel {
    left: 50%;
    width: calc(100% - 32px);
    max-width: 368px;
    transform: translate(-50%, -52%);
  }

  .login-footer {
    left: 0;
    right: 0;
    text-align: center;
  }
}
</style>
