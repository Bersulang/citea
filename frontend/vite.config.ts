import { fileURLToPath } from 'node:url'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

// 项目根目录（本文件所在目录的上一级），无论从哪个目录启动都能找到 .env
const ROOT = fileURLToPath(new URL('..', import.meta.url))

// 端口和后端地址都从项目根目录的 .env 读取（FRONTEND_PORT、BACKEND_HOST、BACKEND_PORT）。
// 开发时前端只访问 Java 后端（BFF），Python AI 服务不对浏览器暴露。
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, ROOT, '')
  const missing = ['FRONTEND_PORT', 'BACKEND_HOST', 'BACKEND_PORT'].filter((k) => !env[k])
  if (missing.length) {
    throw new Error(`项目根目录 .env 缺少：${missing.join('、')}，请参照 .env.example 补全`)
  }
  const port = Number(env.FRONTEND_PORT)
  const proxy = {
    '/api': { target: `http://${env.BACKEND_HOST}:${env.BACKEND_PORT}`, changeOrigin: true },
  }
  return {
    plugins: [vue()],
    server: {
      host: '0.0.0.0',
      port,
      strictPort: true,
      allowedHosts: true,
      proxy,
    },
    preview: {
      host: '0.0.0.0',
      port,
      strictPort: true,
      allowedHosts: true,
      proxy,
    },
  }
})
