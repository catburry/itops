<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { aiApi, kbApi } from '../api'
import AiAssistant from '../components/AiAssistant.vue'
import { getUser } from '../utils/auth'
import { CATEGORY_OPTIONS, categoryLabel } from '../utils/dict'

const user = getUser()
const isStaff = user?.role === 'ADMIN' || user?.role === 'AGENT'

const loading = ref(false)
const docs = ref([])
const kb = ref({})

const categoryType = {
  NETWORK: 'primary',
  HARDWARE: 'warning',
  SOFTWARE: 'success',
  ACCOUNT: 'danger',
  OTHER: 'info'
}

const kbModeLabel = computed(() => {
  const mode = kb.value.mode
  if (mode === 'milvus') return '向量检索（Milvus）'
  if (mode === 'memory') return '内存降级检索'
  if (mode === 'unavailable') return '服务不可用'
  return '未初始化'
})

const kbModeType = computed(() => {
  const mode = kb.value.mode
  if (mode === 'milvus') return 'success'
  if (mode === 'memory') return 'warning'
  return 'info'
})

async function loadStatus() {
  try {
    const res = await aiApi.status()
    kb.value = res.data?.kb || {}
  } catch {
    kb.value = { mode: 'unavailable' }
  }
}

async function loadDocs() {
  loading.value = true
  try {
    const res = await kbApi.documents()
    docs.value = res.data?.documents || []
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

async function refresh() {
  await Promise.all([loadDocs(), loadStatus()])
}

const dialogVisible = ref(false)
const submitting = ref(false)
const reindexing = ref(false)
const formRef = ref()
const form = reactive({ title: '', category: 'OTHER', source: '', content: '' })

const rules = {
  title: [{ required: true, message: '请填写文档标题', trigger: 'blur' }],
  content: [
    { required: true, message: '请填写文档正文', trigger: 'blur' },
    { min: 10, message: '正文至少 10 个字', trigger: 'blur' }
  ]
}

function openCreate() {
  dialogVisible.value = true
}

async function submit() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  submitting.value = true
  try {
    await kbApi.create({ ...form })
    ElMessage.success('文档已入库并完成向量化')
    dialogVisible.value = false
    formRef.value.resetFields()
    Object.assign(form, { title: '', category: 'OTHER', source: '', content: '' })
    refresh()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除文档「${row.title}」吗？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  try {
    await kbApi.remove(row.id)
    ElMessage.success('已删除')
    refresh()
  } catch (error) {
    ElMessage.error(error.message)
  }
}

async function reindex() {
  try {
    await ElMessageBox.confirm('重建索引会重新向量化全部文档，可能需要几十秒，确定继续吗？', '提示', {
      type: 'warning'
    })
  } catch {
    return
  }
  reindexing.value = true
  try {
    const res = await kbApi.reindex()
    ElMessage.success(`重建完成，共 ${res.data?.chunks ?? 0} 个片段`)
    refresh()
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    reindexing.value = false
  }
}

onMounted(refresh)
</script>

<template>
  <el-card class="page-card" shadow="never">
    <template #header>
      <div class="card-header">
        <div>
          <div class="title">IT 运维知识库</div>
          <div class="subtitle">AI 助手回答前会先检索这里的文档，并在回复下方标注引用来源</div>
        </div>
        <div class="actions">
          <el-button @click="refresh">刷新</el-button>
          <el-button v-if="isStaff" :loading="reindexing" @click="reindex">重建索引</el-button>
          <el-button v-if="isStaff" type="primary" @click="openCreate">新增文档</el-button>
        </div>
      </div>
    </template>

    <div class="status-bar">
      <div class="stat">
        <span class="stat-label">检索模式</span>
        <el-tag :type="kbModeType" effect="light">{{ kbModeLabel }}</el-tag>
      </div>
      <div class="stat">
        <span class="stat-label">文档数</span>
        <span class="stat-value">{{ kb.documents ?? docs.length }}</span>
      </div>
      <div class="stat">
        <span class="stat-label">向量片段</span>
        <span class="stat-value">{{ kb.chunks ?? 0 }}</span>
      </div>
      <div class="stat">
        <span class="stat-label">向量模型</span>
        <span class="stat-value">{{ kb.embeddingModel || 'nomic-embed-text' }}</span>
      </div>
    </div>

    <el-alert
      v-if="kb.mode === 'memory'"
      class="tip"
      type="warning"
      :closable="false"
      show-icon
      title="Milvus 当前不可用"
      description="知识库已自动降级为内存向量检索，问答仍可正常使用，但重启服务后需重新导入。"
    />
    <el-alert
      v-else-if="kb.mode === 'unavailable'"
      class="tip"
      type="error"
      :closable="false"
      show-icon
      title="知识库服务不可用"
      :description="kb.error || '请确认 Python AI 服务已启动。'"
    />

    <el-table v-loading="loading" :data="docs" row-key="id" class="table">
      <el-table-column prop="title" label="文档标题" min-width="200">
        <template #default="{ row }">
          <div class="doc-title">{{ row.title }}</div>
          <div class="doc-excerpt">{{ row.excerpt }}</div>
        </template>
      </el-table-column>
      <el-table-column label="分类" width="100">
        <template #default="{ row }">
          <el-tag size="small" effect="plain" :type="categoryType[row.category] || 'info'">
            {{ categoryLabel(row.category) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="source" label="来源" width="150" show-overflow-tooltip />
      <el-table-column prop="chunks" label="片段" width="80" />
      <el-table-column prop="createdAt" label="创建时间" width="170" />
      <el-table-column v-if="isStaff" label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <div class="empty">暂无文档{{ isStaff ? '，点击右上角「新增文档」添加第一篇知识。' : '。' }}</div>
      </template>
    </el-table>

    <el-dialog v-model="dialogVisible" title="新增知识文档" width="620px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" maxlength="100" placeholder="例如：公司 WiFi 无法连接" />
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="form.category" style="width: 100%">
            <el-option v-for="item in CATEGORY_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="来源">
          <el-input v-model="form.source" maxlength="100" placeholder="选填，例如：运维手册 v2" />
        </el-form-item>
        <el-form-item label="正文" prop="content">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="9"
            maxlength="20000"
            show-word-limit
            placeholder="填写处理步骤，建议按 1. 2. 3. 分条描述，便于向量切分与检索"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">提交入库</el-button>
      </template>
    </el-dialog>

    <AiAssistant />
  </el-card>
</template>

<style scoped>
.page-card {
  border-radius: 10px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.title {
  font-size: 17px;
  font-weight: 600;
  color: #1f2d3d;
}

.subtitle {
  margin-top: 4px;
  font-size: 13px;
  color: #8492a6;
}

.actions {
  display: flex;
  gap: 8px;
}

.status-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 28px;
  padding: 14px 18px;
  margin-bottom: 14px;
  background: #f6f9fc;
  border: 1px solid #e6eef6;
  border-radius: 8px;
}

.stat {
  display: flex;
  align-items: center;
  gap: 8px;
}

.stat-label {
  font-size: 13px;
  color: #8492a6;
}

.stat-value {
  font-size: 14px;
  font-weight: 600;
  color: #1f2d3d;
}

.tip {
  margin-bottom: 14px;
}

.doc-title {
  font-size: 14px;
  color: #1f2d3d;
  font-weight: 500;
}

.doc-excerpt {
  margin-top: 2px;
  font-size: 12px;
  color: #a3aeb9;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.empty {
  padding: 24px 0;
  color: #a3aeb9;
  font-size: 13px;
}
</style>
