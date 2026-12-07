import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { sessionApi, type Session } from '../api'

/** 当前用户全部知识库的对话列表，按知识库分组供侧边栏树和问答页共用。 */
export const useSessionStore = defineStore('sessions', () => {
  const all = ref<Session[]>([])
  const loading = ref(false)
  const loaded = ref(false)

  const byKb = computed(() => {
    const map: Record<number, Session[]> = {}
    for (const s of all.value) {
      ;(map[s.kbId] ??= []).push(s)
    }
    return map
  })

  function listFor(kbId: number): Session[] {
    return byKb.value[kbId] ?? []
  }

  function findById(id: number | null): Session | undefined {
    if (id == null) return undefined
    return all.value.find((s) => s.id === id)
  }

  async function loadAll() {
    loading.value = true
    try {
      all.value = await sessionApi.listAll()
      loaded.value = true
    } finally {
      loading.value = false
    }
  }

  function clear() {
    all.value = []
    loaded.value = false
  }

  function refresh() {
    return loadAll()
  }

  function add(s: Session) {
    all.value = [s, ...all.value.filter((x) => x.id !== s.id)]
  }

  async function rename(id: number, title: string) {
    const updated = await sessionApi.rename(id, title)
    const s = all.value.find((x) => x.id === id)
    if (s) {
      s.title = updated.title
      s.updatedAt = updated.updatedAt
    }
  }

  async function remove(id: number) {
    await sessionApi.remove(id)
    all.value = all.value.filter((x) => x.id !== id)
  }

  function removeByKb(kbId: number) {
    all.value = all.value.filter((x) => x.kbId !== kbId)
  }

  return { all, byKb, loading, loaded, listFor, findById, loadAll, clear, refresh, add, rename, remove, removeByKb }
})
