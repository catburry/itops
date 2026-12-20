import axios from 'axios'
import { clearAuth, getToken } from '../utils/auth'

/** 访问 Java 后端，走 vite 代理 */
const backend = axios.create({
  baseURL: '/api',
  timeout: 15000
})

backend.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

backend.interceptors.response.use(
  (response) => {
    const body = response.data
    if (body && typeof body.code === 'number' && body.code !== 0) {
      return Promise.reject(new Error(body.message || '请求失败'))
    }
    return body
  },
  (error) => {
    const status = error.response?.status
    const message = error.response?.data?.message
    if (status === 401) {
      clearAuth()
      if (window.location.pathname !== '/login') {
        window.location.href = '/login'
      }
    }
    let fallback = '网络异常，请确认后端已启动'
    if (status === 403) {
      fallback = '没有操作权限'
    }
    return Promise.reject(new Error(message || fallback))
  }
)

export const authApi = {
  login: (data) => backend.post('/auth/login', data),
  logout: () => backend.post('/auth/logout'),
  me: () => backend.get('/auth/me')
}

export const ticketApi = {
  list: (params) => backend.get('/tickets', { params }),
  detail: (id) => backend.get(`/tickets/${id}`),
  create: (data) => backend.post('/tickets', data),
  updateStatus: (id, status) => backend.put(`/tickets/${id}/status`, { status }),
  assign: (id, assigneeId) => backend.put(`/tickets/${id}/assign`, { assigneeId }),
  comment: (id, content) => backend.post(`/tickets/${id}/comments`, { content }),
  remove: (id) => backend.delete(`/tickets/${id}`),
  agents: () => backend.get('/tickets/agents')
}

/** AI 助手：统一走 Java 代理，自动携带登录 token */
export const aiApi = {
  chat: (data) => backend.post('/ai/chat', data),
  status: () => backend.get('/ai/status')
}

/** 统计看板：后端按当前角色返回对应范围的数据 */
export const statsApi = {
  overview: () => backend.get('/stats/overview')
}

/** 知识库：查询开放给所有登录用户，写操作由后端校验管理员/运维权限 */
export const kbApi = {
  documents: () => backend.get('/ai/kb/documents'),
  create: (data) => backend.post('/ai/kb/documents', data),
  remove: (id) => backend.delete(`/ai/kb/documents/${id}`),
  reindex: () => backend.post('/ai/kb/reindex')
}

/** 直接访问 Python AI 服务，已开启 CORS */
const aiService = axios.create({
  baseURL: 'http://127.0.0.1:8000',
  timeout: 5000
})

export const getAiHealth = () => aiService.get('/api/v1/health')
