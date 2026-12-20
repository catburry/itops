import { createRouter, createWebHistory } from 'vue-router'
import { getToken } from '../utils/auth'

const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/Login.vue'),
    meta: { public: true }
  },
  {
    path: '/',
    component: () => import('../views/Layout.vue'),
    children: [
      { path: '', name: 'dashboard', component: () => import('../views/Dashboard.vue') },
      { path: 'tickets', name: 'tickets', component: () => import('../views/TicketList.vue') },
      { path: 'tickets/:id', name: 'ticket-detail', component: () => import('../views/TicketDetail.vue') },
      { path: 'knowledge', name: 'knowledge', component: () => import('../views/Knowledge.vue') }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  const logged = Boolean(getToken())
  if (!to.meta.public && !logged) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && logged) {
    return '/'
  }
})

export default router
