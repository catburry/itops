<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ticketApi } from '../api'
import AiAssistant from '../components/AiAssistant.vue'
import { getUser } from '../utils/auth'
import {
  categoryLabel,
  priorityLabel,
  priorityType,
  roleLabel,
  statusLabel,
  statusType
} from '../utils/dict'

const route = useRoute()
const router = useRouter()
const user = getUser()
const isStaff = user?.role === 'ADMIN' || user?.role === 'AGENT'

const loading = ref(true)
const detail = ref(null)
const comment = ref('')
const submitting = ref(false)
const acting = ref(false)

const agents = ref([])
const assignVisible = ref(false)
const assigneeId = ref(null)

const canResolve = computed(() => detail.value && !['RESOLVED', 'CLOSED'].includes(detail.value.status))
const canClose = computed(() => detail.value && detail.value.status !== 'CLOSED')
const canStart = computed(() => detail.value?.status === 'PENDING')

async function load() {
  loading.value = true
  try {
    const res = await ticketApi.detail(route.params.id)
    detail.value = res.data
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

async function changeStatus(status) {
  acting.value = true
  try {
    await ticketApi.updateStatus(detail.value.id, status)
    ElMessage.success('状态已更新')
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    acting.value = false
  }
}

async function openAssign() {
  if (!agents.value.length) {
    try {
      const res = await ticketApi.agents()
      agents.value = res.data
    } catch (error) {
      ElMessage.error(error.message)
      return
    }
  }
  assigneeId.value = detail.value.assigneeId
  assignVisible.value = true
}

async function doAssign() {
  if (!assigneeId.value) {
    ElMessage.warning('请选择处理人')
    return
  }
  acting.value = true
  try {
    await ticketApi.assign(detail.value.id, assigneeId.value)
    assignVisible.value = false
    ElMessage.success('已分配处理人')
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    acting.value = false
  }
}

async function submitComment() {
  if (!comment.value.trim()) {
    ElMessage.warning('请先输入回复内容')
    return
  }
  submitting.value = true
  try {
    await ticketApi.comment(detail.value.id, comment.value)
    comment.value = ''
    await load()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <el-page-header class="back" @back="router.push('/tickets')">
      <template #content>
        <span v-if="detail" class="header-title">{{ detail.title }}</span>
      </template>
    </el-page-header>

    <template v-if="detail">
      <el-card class="page-card block" shadow="never">
        <div class="ticket-head">
          <div>
            <div class="ticket-no mono">{{ detail.ticketNo }}</div>
            <div class="meta text-muted">
              由 {{ detail.creatorName }} 创建于 {{ detail.createTime }}
              <span v-if="detail.assigneeName"> · 处理人 {{ detail.assigneeName }}</span>
            </div>
          </div>
          <el-tag :type="statusType(detail.status)" effect="dark" size="large">
            {{ statusLabel(detail.status) }}
          </el-tag>
        </div>

        <el-descriptions :column="3" border class="desc">
          <el-descriptions-item label="分类">{{ categoryLabel(detail.category) }}</el-descriptions-item>
          <el-descriptions-item label="优先级">
            <el-tag size="small" :type="priorityType(detail.priority)" effect="light">
              {{ priorityLabel(detail.priority) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="解决时间">{{ detail.resolveTime || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div class="section-label">问题描述</div>
        <div class="content">{{ detail.content }}</div>

        <div v-if="detail.aiSummary" class="ai-box">
          <span class="ai-tag">AI 摘要</span>
          {{ detail.aiSummary }}
        </div>

        <div v-if="isStaff" class="actions">
          <el-button v-if="canStart" type="primary" :loading="acting" @click="changeStatus('IN_PROGRESS')">
            开始处理
          </el-button>
          <el-button v-if="canResolve" type="success" :loading="acting" @click="changeStatus('RESOLVED')">
            标记已解决
          </el-button>
          <el-button v-if="canClose" :loading="acting" @click="changeStatus('CLOSED')">关闭工单</el-button>
          <el-button plain @click="openAssign">分配处理人</el-button>
        </div>
      </el-card>

      <el-card class="page-card block" shadow="never">
        <template #header>
          <div class="comments-head">
            <span>沟通记录</span>
            <span class="text-muted">{{ detail.comments.length }} 条</span>
          </div>
        </template>

        <div v-if="!detail.comments.length" class="empty">还没有沟通记录，补充信息有助于更快解决</div>

        <div v-for="item in detail.comments" :key="item.id" class="comment-wrap">
          <div v-if="item.type === 'STATUS'" class="status-line">
            <span>{{ item.createTime }} · {{ item.userName }} {{ item.content }}</span>
          </div>
          <div v-else class="comment" :class="{ ai: item.type === 'AI' }">
            <div class="comment-head">
              <span class="comment-user">{{ item.userName }}</span>
              <span class="text-muted">{{ item.createTime }}</span>
            </div>
            <div class="comment-body">{{ item.content }}</div>
          </div>
        </div>

        <div class="reply">
          <el-input
            v-model="comment"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
            placeholder="补充说明或回复对方"
          />
          <div class="reply-actions">
            <el-button type="primary" :loading="submitting" @click="submitComment">发送</el-button>
          </div>
        </div>
      </el-card>
    </template>

    <el-dialog v-model="assignVisible" title="分配处理人" width="420px">
      <el-select v-model="assigneeId" placeholder="请选择运维人员" style="width: 100%">
        <el-option
          v-for="item in agents"
          :key="item.id"
          :label="`${item.realName || item.username}（${roleLabel(item.role)}）`"
          :value="item.id"
        />
      </el-select>
      <template #footer>
        <el-button @click="assignVisible = false">取消</el-button>
        <el-button type="primary" :loading="acting" @click="doAssign">确定</el-button>
      </template>
    </el-dialog>

    <AiAssistant :ticket-no="detail?.ticketNo || ''" @created="load" />
  </div>
</template>

<style scoped>
.back {
  margin-bottom: 16px;
}

.header-title {
  font-size: 16px;
  font-weight: 600;
  color: #1f2d3d;
}

.block {
  margin-bottom: 16px;
}

.ticket-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.ticket-no {
  font-size: 13px;
  color: #409eff;
  margin-bottom: 6px;
}

.meta {
  line-height: 1.8;
}

.desc {
  margin-bottom: 20px;
}

.section-label {
  font-size: 13px;
  font-weight: 600;
  color: #606266;
  margin-bottom: 8px;
}

.content {
  white-space: pre-wrap;
  line-height: 1.8;
  background: #fafbfc;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 14px 16px;
  color: #303133;
}

.ai-box {
  margin-top: 14px;
  padding: 12px 14px;
  border-radius: 8px;
  background: #f0f7ff;
  border: 1px solid #d6e7ff;
  color: #2d5f8b;
  font-size: 13px;
  line-height: 1.7;
}

.ai-tag {
  display: inline-block;
  margin-right: 8px;
  padding: 1px 8px;
  border-radius: 10px;
  background: #409eff;
  color: #fff;
  font-size: 12px;
}

.actions {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px dashed #ebeef5;
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.comments-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
}

.empty {
  color: #a8abb2;
  font-size: 13px;
  padding: 12px 0;
}

.comment-wrap {
  margin-bottom: 14px;
}

.status-line {
  text-align: center;
  color: #a8abb2;
  font-size: 12px;
  padding: 2px 0;
}

.comment {
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 10px 14px;
  background: #fff;
}

.comment.ai {
  background: #f0f7ff;
  border-color: #d6e7ff;
}

.comment-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}

.comment-user {
  font-size: 13px;
  font-weight: 600;
  color: #1f2d3d;
}

.comment-body {
  font-size: 14px;
  line-height: 1.7;
  white-space: pre-wrap;
}

.reply {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px dashed #ebeef5;
}

.reply-actions {
  margin-top: 10px;
  display: flex;
  justify-content: flex-end;
}
</style>
