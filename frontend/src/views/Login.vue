<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '../api'
import { setToken, setUser } from '../utils/auth'

const router = useRouter()
const route = useRoute()

const formRef = ref()
const loading = ref(false)
const form = reactive({ username: 'employee', password: '123456' })

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const demoAccounts = [
  { username: 'employee', name: '员工小李', desc: '提交工单、查看进度' },
  { username: 'agent', name: '运维小王', desc: '接单、分配、回复' },
  { username: 'admin', name: '系统管理员', desc: '全部权限' }
]

function fill(username) {
  form.username = username
  form.password = '123456'
}

async function submit() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  loading.value = true
  try {
    const res = await authApi.login({ ...form })
    setToken(res.data.token)
    setUser(res.data.user)
    ElMessage.success(`欢迎回来，${res.data.user.realName || res.data.user.username}`)
    router.replace(route.query.redirect || '/')
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="brand">
      <h1>IT 运维工单智能 Agent</h1>
      <p class="slogan">让每一张工单都有人接、有记录、有结论</p>
      <ul class="features">
        <li>工单全流程闭环：提交 → 分配 → 处理 → 解决</li>
        <li>AI 助手自动建单、查单，并基于知识库给出带引用的排查建议</li>
        <li>向量检索沉淀团队经验，回答可追溯到原始文档</li>
      </ul>
    </div>

    <div class="panel">
      <el-card class="login-card" shadow="always">
        <h2>账号登录</h2>
        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" placeholder="请输入用户名" />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" />
          </el-form-item>
          <el-button type="primary" class="submit" :loading="loading" @click="submit">登 录</el-button>
        </el-form>

        <div class="demo">
          <div class="demo-title">演示账号（密码均为 123456）</div>
          <div class="demo-list">
            <div v-for="item in demoAccounts" :key="item.username" class="demo-item" @click="fill(item.username)">
              <div class="demo-name">{{ item.name }}</div>
              <div class="demo-desc">{{ item.desc }}</div>
            </div>
          </div>
        </div>
      </el-card>
    </div>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 80px;
  padding: 40px;
  box-sizing: border-box;
  background: linear-gradient(135deg, #1f3a5f 0%, #2d5f8b 55%, #3f8fb8 100%);
}

.brand {
  color: #fff;
  max-width: 460px;
}

.brand h1 {
  margin: 0 0 16px;
  font-size: 34px;
  letter-spacing: 1px;
}

.slogan {
  margin: 0 0 28px;
  font-size: 16px;
  color: rgba(255, 255, 255, 0.82);
}

.features {
  margin: 0;
  padding-left: 20px;
  line-height: 2.1;
  color: rgba(255, 255, 255, 0.75);
  font-size: 14px;
}

.login-card {
  width: 380px;
  border-radius: 14px;
  padding: 8px 12px 4px;
}

.login-card h2 {
  margin: 4px 0 22px;
  font-size: 20px;
  color: #1f2d3d;
}

.submit {
  width: 100%;
  margin-top: 6px;
}

.demo {
  margin-top: 26px;
  padding-top: 18px;
  border-top: 1px dashed #ebeef5;
}

.demo-title {
  font-size: 12px;
  color: #8492a6;
  margin-bottom: 10px;
}

.demo-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.demo-item {
  padding: 8px 12px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.2s;
}

.demo-item:hover {
  border-color: #2d5f8b;
  background: #f0f6fb;
}

.demo-name {
  font-size: 13px;
  color: #303133;
}

.demo-desc {
  font-size: 12px;
  color: #a8abb2;
  margin-top: 2px;
}

@media (max-width: 900px) {
  .login-page {
    flex-direction: column;
    gap: 32px;
  }

  .brand {
    text-align: center;
  }

  .brand h1 {
    font-size: 26px;
  }

  .login-card {
    width: 100%;
    max-width: 380px;
  }
}
</style>
