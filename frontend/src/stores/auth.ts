import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import type { LoginResp, User } from '../api'

const TOKEN_KEY = 'kbqa_token'
const USER_KEY = 'kbqa_user'

function load<T>(key: string): T | null {
  try {
    const v = localStorage.getItem(key)
    return v ? (JSON.parse(v) as T) : null
  } catch {
    return null
  }
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(load<string>(TOKEN_KEY))
  const user = ref<User | null>(load<User>(USER_KEY))
  const loggedIn = computed(() => !!token.value)

  function setLogin(resp: LoginResp) {
    token.value = resp.token
    user.value = resp.user
    try {
      localStorage.setItem(TOKEN_KEY, JSON.stringify(resp.token))
      localStorage.setItem(USER_KEY, JSON.stringify(resp.user))
    } catch {
      /* 隐私模式下无法持久化，仅本次有效 */
    }
  }

  function updateUser(u: User) {
    user.value = u
    try {
      localStorage.setItem(USER_KEY, JSON.stringify(u))
    } catch {
      /* 忽略 */
    }
  }

  function logout() {
    token.value = null
    user.value = null
    try {
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(USER_KEY)
    } catch {
      /* 忽略 */
    }
  }

  return { token, user, loggedIn, setLogin, updateUser, logout }
})
