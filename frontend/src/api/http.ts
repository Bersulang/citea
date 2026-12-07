import axios, { AxiosError } from 'axios'
import { MessagePlugin } from 'tdesign-vue-next'
import router from '../router'
import { useAuthStore } from '../stores/auth'

interface ApiResult<T> {
  code: number
  message: string
  data: T
}

const http = axios.create({ baseURL: '/api', timeout: 60_000 })

http.interceptors.request.use((config) => {
  const auth = useAuthStore()
  if (auth.token) config.headers.Authorization = `Bearer ${auth.token}`
  return config
})

http.interceptors.response.use(
  (res) => res,
  (err: AxiosError<ApiResult<unknown>>) => {
    const status = err.response?.status
    const message = err.response?.data?.message || (status ? `请求失败（${status}）` : '网络错误，请确认后端已启动')
    if (status === 401) {
      useAuthStore().logout()
      router.replace({ name: 'login', query: { redirect: router.currentRoute.value.fullPath } })
    }
    if (!err.config?.headers?.['X-Silent']) MessagePlugin.error(message)
    // 把后端给出的提示放到 message 上，便于调用方就地展示
    if (err.response?.data?.message) err.message = err.response.data.message
    return Promise.reject(err)
  },
)

/** 返回 ApiResult.data */
export async function request<T>(promise: Promise<{ data: ApiResult<T> }>): Promise<T> {
  const res = await promise
  return res.data.data
}

export default http
