import http, { request } from './http'

export interface SystemInfo {
  llmModel: string | null
  embeddingModel: string | null
  embeddingDim: number | null
  maxQuestionLength: number
  maxFileSizeMb: number
  maxRequestSizeMb: number
}

export interface User {
  id: number
  username: string
  nickname: string
}

export interface LoginResp {
  token: string
  user: User
}

export interface Kb {
  id: number
  name: string
  description?: string
  embeddingModel: string
  embeddingDim: number
  docCount: number
  readyCount: number
  createdAt: string
  updatedAt: string
}

export type DocStatus = 'PENDING' | 'PROCESSING' | 'READY' | 'FAILED'

export interface Doc {
  id: number
  kbId: number
  fileName: string
  fileType: string
  fileSize: number
  status: DocStatus
  errorMsg?: string
  charCount?: number
  chunkCount?: number
  createdAt: string
}

export interface UploadResult {
  fileName: string
  success: boolean
  docId?: number
  message: string
}

export interface Chunk {
  id: number
  docId: number
  chunkIndex: number
  headingPath?: string
  sourceType: string
  content: string
  charCount: number
}

export interface ChunkDetail {
  id: number
  docId: number
  docName: string
  chunkIndex: number
  headingPath?: string
  sourceType: string
  content: string
}

export interface Session {
  id: number
  kbId: number
  title: string
  updatedAt: string
}

export interface Citation {
  refNo: number
  chunkId: number | null
  docName: string
  chunkIndex: number
  score?: number
}

export type MessageStatus = 'GENERATING' | 'DONE' | 'NO_EVIDENCE' | 'STOPPED' | 'FAILED'

export interface Message {
  id: number
  parentId?: number | null
  active?: boolean
  role: 'USER' | 'ASSISTANT'
  content: string
  reasoning?: string | null
  reasoningMs?: number | null
  status: MessageStatus
  rewrittenQuery?: string
  retrievalMode?: string
  latencyMs?: number
  citations?: Citation[]
  createdAt?: string
  /** 生成这条回答的模型名称 */
  modelVersion?: string
}

export type ThinkingMode = 'auto' | 'none' | 'toggle' | 'levels' | 'always'
export type ThinkingEffort = 'off' | 'on' | 'low' | 'medium' | 'high'

/** 用户保存的向量（嵌入）模型配置 */
export interface UserEmbeddingModel {
  id: number
  name: string
  baseUrl: string
  model: string
  dimension: number
  keyMask: string
  active: boolean
  updatedAt: string
}

export interface EmbeddingForm {
  name: string
  baseUrl: string
  model: string
  dimension?: number | null
  apiKey?: string
  active?: boolean
}

export interface EmbeddingTestResult {
  model: string
  dimension: number
  latencyMs: number
}

/** 用户保存的模型配置（一个 API Key 可启用多个模型，API Key 只返回末 4 位） */
export interface UserModel {
  id: number
  name: string
  baseUrl: string
  model: string
  models: string[]
  keyMask: string
  extraBody?: string
  thinkingMode?: ThinkingMode
  updatedAt: string
}

export interface ModelForm {
  name: string
  baseUrl: string
  model?: string
  models?: string[]
  apiKey?: string
  extraBody?: string
  thinkingMode?: ThinkingMode
}

export interface ModelTestResult {
  model: string
  latencyMs: number
  reply: string
}

export const authApi = {
  login: (username: string, password: string) =>
    request<LoginResp>(http.post('/auth/login', { username, password })),
  register: (username: string, password: string, nickname?: string) =>
    request<LoginResp>(http.post('/auth/register', { username, password, nickname })),
  me: () => request<User>(http.get('/auth/me')),
  updateProfile: (nickname: string) => request<User>(http.patch('/auth/profile', { nickname })),
  changePassword: (currentPassword: string, newPassword: string) =>
    request<void>(http.put('/auth/password', { currentPassword, newPassword })),
}

export const systemApi = {
  info: () => request<SystemInfo>(http.get('/system/info')),
}

export const kbApi = {
  list: () => request<Kb[]>(http.get('/kbs')),
  create: (name: string, description?: string) => request<Kb>(http.post('/kbs', { name, description })),
  update: (id: number, name: string, description?: string) =>
    request<Kb>(http.put(`/kbs/${id}`, { name, description })),
  remove: (id: number) => request<void>(http.delete(`/kbs/${id}`)),
}

export const docApi = {
  list: (kbId: number) => request<Doc[]>(http.get(`/kbs/${kbId}/documents`)),
  upload: (kbId: number, files: File[]) => {
    const form = new FormData()
    files.forEach((f) => form.append('files', f))
    return request<UploadResult[]>(http.post(`/kbs/${kbId}/documents`, form, { timeout: 120_000 }))
  },
  remove: (id: number) => request<void>(http.delete(`/documents/${id}`)),
  reindex: (id: number) => request<void>(http.post(`/documents/${id}/reindex`)),
  reindexKb: (kbId: number) => request<number>(http.post(`/kbs/${kbId}/reindex`)),
  chunks: (id: number) => request<Chunk[]>(http.get(`/documents/${id}/chunks`)),
  chunk: (chunkId: number) => request<ChunkDetail>(http.get(`/chunks/${chunkId}`)),
}

export const modelApi = {
  list: () => request<UserModel[]>(http.get('/models')),
  create: (form: ModelForm) => request<UserModel>(http.post('/models', form)),
  update: (id: number, form: ModelForm) => request<UserModel>(http.put(`/models/${id}`, form)),
  remove: (id: number) => request<void>(http.delete(`/models/${id}`)),
  // 在线拉取该接口和 API Key 下可用的对话模型列表
  discover: (req: { id?: number; baseUrl: string; apiKey?: string }) =>
    request<string[]>(http.post('/models/discover', req, { timeout: 25_000, headers: { 'X-Silent': '1' } })),
  // 测试可能较慢，且错误信息在界面上就地展示，不弹全局提示
  test: (form: ModelForm & { id?: number; model: string }) =>
    request<ModelTestResult>(http.post('/models/test', form, { timeout: 90_000, headers: { 'X-Silent': '1' } })),
}

export const embeddingApi = {
  list: () => request<UserEmbeddingModel[]>(http.get('/embedding-models')),
  create: (form: EmbeddingForm) => request<UserEmbeddingModel>(http.post('/embedding-models', form)),
  update: (id: number, form: EmbeddingForm) => request<UserEmbeddingModel>(http.put(`/embedding-models/${id}`, form)),
  activate: (id: number) => request<UserEmbeddingModel>(http.post(`/embedding-models/${id}/activate`)),
  remove: (id: number) => request<void>(http.delete(`/embedding-models/${id}`)),
  discover: (req: { id?: number; baseUrl: string; apiKey?: string }) =>
    request<string[]>(http.post('/embedding-models/discover', req, { timeout: 25_000, headers: { 'X-Silent': '1' } })),
  test: (req: { id?: number; baseUrl: string; model: string; dimension?: number | null; apiKey?: string }) =>
    request<EmbeddingTestResult>(http.post('/embedding-models/test', req, { timeout: 60_000, headers: { 'X-Silent': '1' } })),
}

export const sessionApi = {
  listAll: () => request<Session[]>(http.get('/sessions')),
  list: (kbId: number) => request<Session[]>(http.get(`/kbs/${kbId}/sessions`)),
  create: (kbId: number) => request<Session>(http.post(`/kbs/${kbId}/sessions`, {})),
  rename: (id: number, title: string) => request<Session>(http.patch(`/sessions/${id}`, { title })),
  remove: (id: number) => request<void>(http.delete(`/sessions/${id}`)),
  messages: (id: number) => request<Message[]>(http.get(`/sessions/${id}/messages`)),
  activateMessage: (sessionId: number, messageId: number) =>
    request<void>(http.put(`/sessions/${sessionId}/messages/${messageId}/activate`)),
}
