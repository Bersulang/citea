import { defineStore } from 'pinia'
import { ref } from 'vue'
import { systemApi, type SystemInfo } from '../api'

/** 后端当前生效的模型和限制（来自 .env），登录后加载一次。 */
export const useSystemStore = defineStore('system', () => {
  const info = ref<SystemInfo | null>(null)
  let loading: Promise<SystemInfo> | null = null

  function load() {
    if (info.value) return Promise.resolve(info.value)
    loading ??= systemApi.info().then((v) => (info.value = v)).finally(() => (loading = null))
    return loading
  }

  return { info, load }
})
