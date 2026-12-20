<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ticketApi } from '../api'
import AiAssistant from '../components/AiAssistant.vue'
import { getUser } from '../utils/auth'
import {
  CATEGORY_OPTIONS,
  PRIORITY_OPTIONS,
  STATUS_OPTIONS,
  categoryLabel,
  priorityLabel,
  priorityType,
  statusLabel,
  statusType
} from '../utils/dict'

const router = useRouter()
const user = getUser()
const isStaff = user?.role === 'ADMIN' || user?.role === 'AGENT'

const loading = ref(false)
const list = ref([])
const total = ref(0)
const query = reactive({ page: 1, size: 10, status: '', keyword: '', mine: false })

async function load() {
  loading.value = true
  try {
    const res = await ticketApi.list({
      page: query.page,
      size: query.size,
      status: query.status || undefined,
      keyword: query.keyword || undefined,
      mine: isStaff ? query.mine : undefined
    })
    list.value = res.data.records
    total.value = Number(res.data.total)
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  query.status = ''
  query.keyword = ''
  query.mine = false
  search()
}

const dialogVisible = ref(false)
const formRef = ref()
const submitting = ref(false)
const form = reactive({ title: '', content: '', category: 'OTHER', priority: 'MEDIUM' })

const rules = {
  title: [{ required: true, message: '请填写工单标题', trigger: 'blur' }],
  content: [{ required: true, message: '请描述遇到的问题', trigger: 'blur' }]
}

function openCreate() {
  dialogVisible.value = true
}

async function create() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  try {
    const res = await ticketApi.create({ ...form })
    ElMessage.success(`工单 ${res.data.ticketNo} 已提交`)
    dialogVisible.value = false
    Object.assign(form, { title: '', content: '', category: 'OTHER', priority: 'MEDIUM' })
    formRef.value.resetFields()
    search()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

function canDelete(row) {
  return user?.role === 'ADMIN' || (row.creatorId === user?.id && row.status === 'PENDING')
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除工单 ${row.ticketNo} 吗？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  try {
    await ticketApi.remove(row.id)
    ElMessage.success('已删除')
    load()
  } catch (error) {
    ElMessage.error(error.message)
  }
}

onMounted(load)
</script>

<template>
  <el-card class="page-card" shadow="never">
    <template #header>
      <div class="card-header">
        <div>
          <div class="title">{{ isStaff ? '全部工单' : '我的工单' }}</div>
          <div class="text-muted">共 {{ total }} 条记录</div>
        </div>
        <el-button type="primary" @click="openCreate">新建工单</el-button>
      </div>
    </template>

    <div class="filters">
      <el-input
        v-model="query.keyword"
        placeholder="搜索标题或内容"
        clearable
        class="filter-item keyword"
        @keyup.enter="search"
      />
      <el-select v-model="query.status" placeholder="全部状态" clearable class="filter-item">
        <el-option v-for="item in STATUS_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-checkbox v-if="isStaff" v-model="query.mine" @change="search">只看我创建的</el-checkbox>
      <el-button type="primary" plain @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
    </div>

    <el-table v-loading="loading" :data="list" stripe @row-dblclick="(row) => router.push(`/tickets/${row.id}`)">
      <el-table-column label="工单号" width="170">
        <template #default="{ row }">
          <el-link type="primary" @click="router.push(`/tickets/${row.id}`)">{{ row.ticketNo }}</el-link>
        </template>
      </el-table-column>
      <el-table-column prop="title" label="标题" min-width="220" show-overflow-tooltip />
      <el-table-column label="分类" width="90">
        <template #default="{ row }">{{ categoryLabel(row.category) }}</template>
      </el-table-column>
      <el-table-column label="优先级" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="priorityType(row.priority)" effect="light">
            {{ priorityLabel(row.priority) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="statusType(row.status)" effect="dark">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="creatorName" label="创建人" width="100" />
      <el-table-column label="处理人" width="100">
        <template #default="{ row }">{{ row.assigneeName || '—' }}</template>
      </el-table-column>
      <el-table-column prop="createTime" label="创建时间" width="170" />
      <el-table-column label="操作" width="130" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="router.push(`/tickets/${row.id}`)">查看</el-button>
          <el-button v-if="canDelete(row)" link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <div class="empty">暂无工单，点击右上角「新建工单」提交第一条</div>
      </template>
    </el-table>

    <div class="pagination">
      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="load"
        @size-change="search"
      />
    </div>

    <el-dialog v-model="dialogVisible" title="新建工单" width="560px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" maxlength="200" show-word-limit placeholder="一句话描述问题" />
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="form.category">
            <el-option v-for="item in CATEGORY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-radio-group v-model="form.priority">
            <el-radio-button v-for="item in PRIORITY_OPTIONS" :key="item.value" :value="item.value">
              {{ item.label }}
            </el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="问题描述" prop="content">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="6"
            maxlength="2000"
            show-word-limit
            placeholder="请补充现象、时间、影响范围，便于运维快速定位"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="create">提交工单</el-button>
      </template>
    </el-dialog>
  </el-card>

  <AiAssistant @created="load" />
</template>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.title {
  font-size: 17px;
  font-weight: 600;
  color: #1f2d3d;
}

.filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}

.filter-item {
  width: 160px;
}

.keyword {
  width: 260px;
}

.pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.empty {
  padding: 24px 0;
  color: #a8abb2;
  font-size: 13px;
}
</style>
