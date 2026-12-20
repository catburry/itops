<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { authApi } from '../api'
import { clearAuth, getUser } from '../utils/auth'
import { roleLabel } from '../utils/dict'

const router = useRouter()
const route = useRoute()
const user = getUser()

const displayName = computed(() => user?.realName || user?.username || '未登录')
const onDashboard = computed(() => route.path === '/')
const onTickets = computed(() => route.path.startsWith('/tickets'))
const onKnowledge = computed(() => route.path.startsWith('/knowledge'))

async function logout() {
  try {
    await ElMessageBox.confirm('确定退出登录吗？', '提示', { type: 'warning' })
  } catch {
    return
  }
  try {
    await authApi.logout()
  } catch {
    // 无状态 token，即使接口失败也直接清理本地登录态
  }
  clearAuth()
  ElMessage.success('已退出登录')
  router.replace('/login')
}
</script>

<template>
  <el-container class="layout">
    <el-header class="header">
      <div class="logo">
        <span class="logo-mark">IT</span>
        <span class="logo-text">运维工单智能 Agent</span>
        <nav class="nav">
          <router-link to="/" class="nav-link" :class="{ active: onDashboard }">概览</router-link>
          <router-link to="/tickets" class="nav-link" :class="{ active: onTickets }">工单</router-link>
          <router-link to="/knowledge" class="nav-link" :class="{ active: onKnowledge }">知识库</router-link>
        </nav>
      </div>
      <div class="user-area">
        <el-tag size="small" effect="plain">{{ roleLabel(user?.role) }}</el-tag>
        <span class="username">{{ displayName }}</span>
        <el-button link type="primary" @click="logout">退出登录</el-button>
      </div>
    </el-header>

    <el-main class="main">
      <router-view />
    </el-main>
  </el-container>
</template>

<style scoped>
.layout {
  min-height: 100vh;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  height: auto;
  min-height: 60px;
  padding: 10px 20px;
  background: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(8px);
  border-bottom: 1px solid #e4e7ed;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.04);
  position: sticky;
  top: 0;
  z-index: 100;
}

.logo {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.logo-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: 8px;
  background: linear-gradient(135deg, #2d5f8b, #3f8fb8);
  color: #fff;
  font-size: 13px;
  font-weight: 700;
}

.logo-text {
  font-size: 16px;
  font-weight: 600;
  color: #1f2d3d;
}

.nav {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-left: 20px;
}

.nav-link {
  padding: 6px 14px;
  border-radius: 6px;
  font-size: 14px;
  color: #5b6b7c;
  text-decoration: none;
  transition: all 0.2s;
}

.nav-link:hover {
  color: #2d5f8b;
  background: #f0f6fb;
}

.nav-link.active {
  color: #fff;
  background: linear-gradient(135deg, #2d5f8b, #3f8fb8);
}

.user-area {
  display: flex;
  align-items: center;
  gap: 12px;
}

.username {
  font-size: 14px;
  color: #303133;
}

.main {
  padding: 24px;
  max-width: 1320px;
  width: 100%;
  margin: 0 auto;
  box-sizing: border-box;
}

@media (max-width: 720px) {
  .header {
    padding: 8px 12px;
  }

  .logo-text {
    display: none;
  }

  .nav {
    margin-left: 4px;
    gap: 2px;
  }

  .nav-link {
    padding: 5px 10px;
    font-size: 13px;
  }

  .username {
    display: none;
  }

  .main {
    padding: 16px 12px 28px;
  }
}
</style>
