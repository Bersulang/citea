import { fetchEventSource } from '@microsoft/fetch-event-source'
import { useAuthStore } from '../stores/auth'
import type { ThinkingEffort } from './index'

export interface Source {
  ref_no: number
  chunk_id: number
  doc_id: number
  doc_name: string
  chunk_index: number
  heading_path: string
  score: number
  snippet: string
}

export interface ChatHandlers {
  onStart?: (d: { user_message_id: number; assistant_message_id: number; parent_id?: number }) => void
  onMeta?: (d: { rewritten_query: string | null; mode: string; sources: Source[] }) => void
  onReasoning?: (text: string) => void
  onToken?: (text: string) => void
  onDone?: (d: {
    status: string
    citations: number[]
    latency_ms: number
    ttft_ms?: number
    reasoning_ms?: number | null
    message_id: number
    model?: string | null
  }) => void
  onError?: (message: string) => void
}

class FatalError extends Error {}

export interface AskOptions {
  question: string
  /** vector / bm25 / none */
  mode: string
  /** 已保存模型配置的 ID；null 表示回退环境默认模型 */
  modelId: number | null
  /** 同一 API Key 下启用的具体模型名称 */
  modelName?: string | null
  /** 思考强度；null/undefined 表示沿用模型默认配置 */
  thinkingEffort?: ThinkingEffort | null
}

export type RegenerateOptions = Omit<AskOptions, 'question'>

async function postSse(
  url: string,
  body: unknown,
  handlers: ChatHandlers,
  controller: AbortController,
) {
  const token = useAuthStore().token
  await fetchEventSource(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream, application/json',
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify(body),
    signal: controller.signal,
    openWhenHidden: true,
    async onopen(res) {
      const type = res.headers.get('content-type') || ''
      if (res.ok && type.includes('text/event-stream')) return
      let message = `请求失败（${res.status}）`
      try {
        message = (await res.json()).message || message
      } catch {
        /* 忽略 */
      }
      throw new FatalError(message)
    },
    onmessage(ev) {
      if (!ev.event) return // 心跳
      const data = ev.data ? JSON.parse(ev.data) : {}
      switch (ev.event) {
        case 'start':
          handlers.onStart?.(data)
          break
        case 'meta':
          handlers.onMeta?.(data)
          break
        case 'reasoning':
          handlers.onReasoning?.(data.text)
          break
        case 'token':
          handlers.onToken?.(data.text)
          break
        case 'done':
          handlers.onDone?.(data)
          break
        case 'error':
          handlers.onError?.(data.message)
          break
      }
    },
    onerror(err) {
      // 不自动重连：问答请求不是幂等的
      throw err instanceof FatalError ? err : new FatalError('连接中断，请重试')
    },
  })
}

/** 流式提问。调用 controller.abort() 即“停止生成”，取消会一路传到 AI 服务。 */
export async function streamChat(
  sessionId: number,
  ask: AskOptions,
  handlers: ChatHandlers,
  controller: AbortController,
) {
  await postSse(`/api/sessions/${sessionId}/chat`, ask, handlers, controller)
}

/** 原地重新回答：针对已有的用户提问生成一个新的回答版本，不追加重复的用户消息。 */
export async function streamRegenerate(
  sessionId: number,
  messageId: number,
  opts: RegenerateOptions,
  handlers: ChatHandlers,
  controller: AbortController,
) {
  await postSse(`/api/sessions/${sessionId}/messages/${messageId}/regenerate`, opts, handlers, controller)
}
