import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from './stores/auth'
import { useWorkspaceStore } from './stores/workspace'
import { doneProgress, startProgress } from './utils/progress'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('./views/LoginView.vue'), meta: { public: true } },
    {
      path: '/',
      component: () => import('./layouts/MainLayout.vue'),
      children: [
        {
          // 与 ChatGPT 一样，登录后直接进入对话：
          // 优先上次使用的知识库，其次最近更新的知识库；一个都没有时显示欢迎页，引导创建
          path: '',
          name: 'home',
          component: () => import('./views/WelcomeView.vue'),
          beforeEnter: async () => {
            const ws = useWorkspaceStore()
            if (ws.current) return { name: 'chat', params: { kbId: ws.current.id } }
            try {
              const kbs = await ws.loadKbs()
              if (kbs.length) {
                const kb = [...kbs].sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))[0]
                ws.setCurrent({ id: kb.id, name: kb.name })
                return { name: 'chat', params: { kbId: kb.id } }
              }
            } catch {
              /* 加载失败时停留在欢迎页 */
            }
            return true
          },
        },
        { path: 'kbs', name: 'kbs', component: () => import('./views/KbListView.vue') },
        { path: 'kb/:kbId/documents', name: 'documents', component: () => import('./views/DocumentsView.vue') },
        { path: 'kb/:kbId/chat/:sessionId?', name: 'chat', component: () => import('./views/ChatView.vue') },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach((to) => {
  startProgress()
  const auth = useAuthStore()
  if (!to.meta.public && !auth.loggedIn) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (to.name === 'login' && auth.loggedIn) return { name: 'home' }
})

router.afterEach(() => doneProgress())
router.onError(() => doneProgress())

export default router
