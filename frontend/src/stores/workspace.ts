import { defineStore } from 'pinia'
import { ref } from 'vue'
import { kbApi, type Kb } from '../api'
import { useAuthStore } from './auth'

const KEY = 'kbqa_current_kb'

interface CurrentKb {
  id: number
  name: string
}

/** 本地记录带上用户编号，换账号登录时不会沿用上一个账号的知识库 */
interface StoredKb extends CurrentKb {
  uid?: number
}

function load(uid?: number): CurrentKb | null {
  try {
    const v = localStorage.getItem(KEY)
    const kb = v ? (JSON.parse(v) as StoredKb) : null
    return kb && uid != null && kb.uid === uid ? { id: kb.id, name: kb.name } : null
  } catch {
    return null
  }
}

/**
 * 当前正在使用的知识库，以及全部知识库列表。
 * 侧边栏的对话记录、顶部的知识库切换器都以此为准。
 */
export const useWorkspaceStore = defineStore('workspace', () => {
  const auth = useAuthStore()
  const current = ref<CurrentKb | null>(load(auth.user?.id))
  const kbs = ref<Kb[]>([])

  function setCurrent(kb: CurrentKb | null) {
    current.value = kb ? { id: kb.id, name: kb.name } : null
    try {
      if (kb) localStorage.setItem(KEY, JSON.stringify({ id: kb.id, name: kb.name, uid: auth.user?.id }))
      else localStorage.removeItem(KEY)
    } catch {
      /* 无法持久化时仅本次有效 */
    }
  }

  /** 重新加载知识库列表；当前知识库被删除或改名时同步更新。 */
  async function loadKbs() {
    kbs.value = await kbApi.list()
    if (current.value) {
      const cur = kbs.value.find((k) => k.id === current.value!.id)
      setCurrent(cur ? { id: cur.id, name: cur.name } : null)
    }
    return kbs.value
  }

  /** 登录后按新账号重新读取 */
  function restore() {
    current.value = load(auth.user?.id)
    kbs.value = []
  }

  return { current, kbs, setCurrent, loadKbs, restore }
})
