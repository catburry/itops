<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { statsApi } from '../api'
import { categoryLabel, priorityLabel, statusLabel } from '../utils/dict'

const router = useRouter()
const loading = ref(false)
const data = ref(null)

const scopeText = computed(() => (data.value?.scope === 'MINE' ? '仅统计我的工单' : '全部工单与团队数据'))
const tickets = computed(() => data.value?.tickets || {})
const byStatus = computed(() => data.value?.byStatus || [])
const byPriority = computed(() => data.value?.byPriority || [])
const byCategory = computed(() => data.value?.byCategory || [])
const trend = computed(() => data.value?.trend || [])
const ai = computed(() => data.value?.ai || { total: 0, degraded: 0, today: 0 })
const kb = computed(() => data.value?.kb || { available: false, documents: 0, chunks: 0 })

const STATUS_COLORS = {
  PENDING: '#9aa5b1',
  IN_PROGRESS: '#2d5f8b',
  RESOLVED: '#35a06f',
  CLOSED: '#cdd3da'
}
const PRIORITY_COLORS = {
  LOW: '#9aa5b1',
  MEDIUM: '#3f8fb8',
  HIGH: '#e6a23c',
  URGENT: '#e15554'
}
const CATEGORY_COLORS = ['#2d5f8b', '#3f8fb8', '#5fb0c9', '#7fc4b4', '#b0b8c4']

const activeTotal = computed(() => (tickets.value.pending || 0) + (tickets.value.inProgress || 0))
const resolveRate = computed(() => {
  const total = tickets.value.total || 0
  if (!total) return 0
  return Math.round(((tickets.value.resolved || 0) + (tickets.value.closed || 0)) / total * 100)
})
const todayNew = computed(() => trend.value[trend.value.length - 1]?.count || 0)
const trendMax = computed(() => Math.max(1, ...trend.value.map((item) => item.count)))
const categoryMax = computed(() => Math.max(1, ...byCategory.value.map((item) => item.count)))
const priorityMax = computed(() => Math.max(1, ...byPriority.value.map((item) => item.count)))
const aiRateText = computed(() => {
  const total = ai.value.total || 0
  if (!total) return '暂无对话'
  const rate = Math.round((total - (ai.value.degraded || 0)) / total * 100)
  return `正常应答 ${rate}%`
})
const aiRateType = computed(() => {
  const total = ai.value.total || 0
  if (!total) return 'info'
  const rate = (total - (ai.value.degraded || 0)) / total
  if (rate >= 0.9) return 'success'
  return rate >= 0.7 ? 'warning' : 'danger'
})
const kbMode = computed(() => {
  if (!kb.value.available) return { text: '未连接', type: 'danger' }
  if (kb.value.mode === 'milvus') return { text: 'Milvus 向量库', type: 'success' }
  return { text: '内存降级模式', type: 'warning' }
})

const kpis = computed(() => [
  {
    label: '工单总数',
    value: tickets.value.total || 0,
    hint: `今日新增 ${todayNew.value} 条`,
    tone: 'blue'
  },
  {
    label: '待处理',
    value: tickets.value.pending || 0,
    hint: '等待分派或接单',
    tone: 'gray'
  },
  {
    label: '处理中',
    value: tickets.value.inProgress || 0,
    hint: '运维处理中',
    tone: 'cyan'
  },
  {
    label: '我的待办',
    value: tickets.value.myTodo || 0,
    hint: data.value?.scope === 'MINE' ? '我未结束的工单' : '指派给我的未结束工单',
    tone: 'amber'
  }
])

const donutStyle = computed(() => {
  const total = tickets.value.total || 0
  if (!total) return { background: '#edf1f5' }
  let cursor = 0
  const stops = []
  byStatus.value.forEach((item) => {
    if (!item.count) return
    const start = cursor
    cursor += (item.count / total) * 100
    stops.push(`${STATUS_COLORS[item.key] || '#c0c4cc'} ${start.toFixed(2)}% ${cursor.toFixed(2)}%`)
  })
  if (!stops.length) return { background: '#edf1f5' }
  return { background: `conic-gradient(${stops.join(', ')})` }
})

const percentOf = (count) => {
  const total = tickets.value.total || 0
  return total ? Math.round((count / total) * 100) : 0
}

async function load() {
  loading.value = true
  try {
    const res = await statsApi.overview()
    data.value = res.data
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="dashboard">
    <div class="page-head">
      <div>
        <h2 class="page-title">运维概览</h2>
        <p class="text-muted page-sub">工单流转、AI 助手与知识库运行情况 · {{ scopeText }}</p>
      </div>
      <div class="head-actions">
        <el-button plain @click="router.push('/tickets')">查看工单</el-button>
        <el-button type="primary" :loading="loading" @click="load">刷新数据</el-button>
      </div>
    </div>

    <div v-if="loading && !data" class="kpi-grid">
      <el-skeleton v-for="n in 4" :key="n" animated>
        <template #template>
          <el-skeleton-item variant="rect" style="height: 104px; border-radius: 12px" />
        </template>
      </el-skeleton>
    </div>

    <el-card v-else-if="!data" class="page-card empty-card" shadow="never">
      <div class="empty-tip">看板数据加载失败，请确认后端已启动后刷新重试</div>
    </el-card>

    <template v-else>
      <div class="kpi-grid">
        <div v-for="item in kpis" :key="item.label" class="kpi" :class="`tone-${item.tone}`">
          <div class="kpi-label">{{ item.label }}</div>
          <div class="kpi-value">{{ item.value }}</div>
          <div class="kpi-hint">{{ item.hint }}</div>
        </div>
      </div>

      <div class="grid-2">
        <el-card class="page-card panel" shadow="never">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">状态分布</span>
              <span class="text-muted">解决率 {{ resolveRate }}%</span>
            </div>
          </template>
          <div class="donut-row">
            <div class="donut" :style="donutStyle">
              <div class="donut-hole">
                <span class="donut-value">{{ tickets.total || 0 }}</span>
                <span class="donut-label">工单总数</span>
              </div>
            </div>
            <div class="legend">
              <div v-for="item in byStatus" :key="item.key" class="legend-item">
                <span class="dot" :style="{ background: STATUS_COLORS[item.key] }"></span>
                <span class="legend-name">{{ statusLabel(item.key) }}</span>
                <span class="legend-count">{{ item.count }}</span>
                <span class="legend-percent">{{ percentOf(item.count) }}%</span>
              </div>
            </div>
          </div>
        </el-card>

        <el-card class="page-card panel" shadow="never">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">近 7 天新增</span>
              <span class="text-muted">今日 {{ todayNew }} 条</span>
            </div>
          </template>
          <div class="trend">
            <div v-for="item in trend" :key="item.date" class="trend-col">
              <span class="trend-value">{{ item.count }}</span>
              <div class="trend-track">
                <div
                  class="trend-bar"
                  :style="{ height: item.count ? `${Math.max(8, (item.count / trendMax) * 100)}%` : '3px' }"
                ></div>
              </div>
              <span class="trend-label">{{ item.label }}</span>
            </div>
          </div>
        </el-card>
      </div>

      <div class="grid-4">
        <el-card class="page-card panel" shadow="never">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">分类分布</span>
              <span class="text-muted">{{ activeTotal }} 条活跃</span>
            </div>
          </template>
          <div class="bar-list">
            <div v-for="(item, index) in byCategory" :key="item.key" class="bar-item">
              <div class="bar-head">
                <span>{{ categoryLabel(item.key) }}</span>
                <span class="bar-count">{{ item.count }}</span>
              </div>
              <div class="bar-track">
                <div
                  class="bar-fill"
                  :style="{
                    width: `${item.count ? Math.max(4, (item.count / categoryMax) * 100) : 0}%`,
                    background: CATEGORY_COLORS[index % CATEGORY_COLORS.length]
                  }"
                ></div>
              </div>
            </div>
          </div>
        </el-card>

        <el-card class="page-card panel" shadow="never">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">优先级分布</span>
              <span class="text-muted">{{ tickets.total || 0 }} 条</span>
            </div>
          </template>
          <div class="bar-list">
            <div v-for="item in byPriority" :key="item.key" class="bar-item">
              <div class="bar-head">
                <span>{{ priorityLabel(item.key) }}</span>
                <span class="bar-count">{{ item.count }}</span>
              </div>
              <div class="bar-track">
                <div
                  class="bar-fill"
                  :style="{
                    width: `${item.count ? Math.max(4, (item.count / priorityMax) * 100) : 0}%`,
                    background: PRIORITY_COLORS[item.key]
                  }"
                ></div>
              </div>
            </div>
          </div>
        </el-card>

        <el-card class="page-card panel" shadow="never">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">AI 助手</span>
              <el-tag size="small" :type="aiRateType" effect="plain">{{ aiRateText }}</el-tag>
            </div>
          </template>
          <div class="stat-row">
            <div class="stat">
              <span class="stat-value">{{ ai.today }}</span>
              <span class="stat-label">今日对话</span>
            </div>
            <div class="stat">
              <span class="stat-value">{{ ai.total }}</span>
              <span class="stat-label">累计对话</span>
            </div>
            <div class="stat" :class="{ warn: ai.degraded > 0 }">
              <span class="stat-value">{{ ai.degraded }}</span>
              <span class="stat-label">降级次数</span>
            </div>
          </div>
          <p class="kb-desc text-muted">
            AI 支持自动建单、查询工单进度，并基于知识库给出带引用的排查建议。
          </p>
        </el-card>

        <el-card class="page-card panel" shadow="never">
          <template #header>
            <div class="panel-head">
              <span class="panel-title">知识库</span>
              <el-tag size="small" :type="kbMode.type" effect="plain">{{ kbMode.text }}</el-tag>
            </div>
          </template>
          <div class="stat-row">
            <div class="stat">
              <span class="stat-value">{{ kb.documents || 0 }}</span>
              <span class="stat-label">文档</span>
            </div>
            <div class="stat">
              <span class="stat-value">{{ kb.chunks || 0 }}</span>
              <span class="stat-label">知识片段</span>
            </div>
          </div>
          <p class="kb-desc text-muted">
            {{
              kb.available
                ? '运维手册与常见问题已向量化，AI 回答会附上引用来源。'
                : 'AI 服务暂不可用，知识库检索降级，可稍后重试。'
            }}
          </p>
          <el-button type="primary" plain class="kb-btn" @click="router.push('/knowledge')">
            进入知识库
          </el-button>
        </el-card>
      </div>
    </template>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.page-title {
  margin: 0 0 4px;
  font-size: 20px;
  font-weight: 600;
  color: var(--ink);
}

.page-sub {
  margin: 0;
}

.head-actions {
  display: flex;
  gap: 10px;
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 14px;
  margin-bottom: 14px;
}

.kpi {
  position: relative;
  padding: 16px 18px;
  border-radius: 12px;
  background: #fff;
  border: 1px solid var(--line);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}

.kpi::before {
  content: '';
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 4px;
}

.tone-blue::before {
  background: linear-gradient(180deg, #2d5f8b, #3f8fb8);
}

.tone-gray::before {
  background: #9aa5b1;
}

.tone-cyan::before {
  background: #5fb0c9;
}

.tone-amber::before {
  background: #e6a23c;
}

.kpi-label {
  font-size: 13px;
  color: var(--muted);
}

.kpi-value {
  margin: 6px 0 4px;
  font-size: 28px;
  font-weight: 700;
  color: var(--ink);
  line-height: 1.1;
}

.kpi-hint {
  font-size: 12px;
  color: #99a6b5;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1.2fr;
  gap: 14px;
  margin-bottom: 14px;
}

.grid-4 {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(230px, 1fr));
  gap: 14px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.panel-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
}

.donut-row {
  display: flex;
  align-items: center;
  gap: 24px;
}

.donut {
  position: relative;
  width: 132px;
  height: 132px;
  border-radius: 50%;
  flex: none;
}

.donut-hole {
  position: absolute;
  inset: 18px;
  border-radius: 50%;
  background: #fff;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}

.donut-value {
  font-size: 24px;
  font-weight: 700;
  color: var(--ink);
}

.donut-label {
  font-size: 12px;
  color: var(--muted);
}

.legend {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.legend-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex: none;
}

.legend-name {
  color: #5b6b7c;
}

.legend-count {
  margin-left: auto;
  font-weight: 600;
  color: var(--ink);
}

.legend-percent {
  width: 42px;
  text-align: right;
  color: var(--muted);
}

.trend {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 8px;
  padding-top: 6px;
}

.trend-col {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.trend-value {
  font-size: 12px;
  color: #5b6b7c;
  font-weight: 600;
}

.trend-track {
  width: 100%;
  height: 118px;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  background: linear-gradient(180deg, #f7fafc, #fff);
  border-radius: 6px;
}

.trend-bar {
  width: 55%;
  max-width: 32px;
  border-radius: 5px 5px 0 0;
  background: linear-gradient(180deg, #4a9bc4, #2d5f8b);
  transition: height 0.4s ease;
}

.trend-label {
  font-size: 12px;
  color: #99a6b5;
}

.bar-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.bar-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  color: #5b6b7c;
  margin-bottom: 5px;
}

.bar-count {
  font-weight: 600;
  color: var(--ink);
}

.bar-track {
  height: 6px;
  border-radius: 3px;
  background: #f0f3f7;
  overflow: hidden;
}

.bar-fill {
  height: 100%;
  border-radius: 3px;
  transition: width 0.4s ease;
}

.stat-row {
  display: flex;
  gap: 10px;
}

.stat {
  flex: 1;
  padding: 12px;
  border-radius: 10px;
  background: #f7fafc;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.stat.warn {
  background: #fff7e8;
}

.stat-value {
  font-size: 21px;
  font-weight: 700;
  color: var(--ink);
}

.stat-label {
  font-size: 12px;
  color: var(--muted);
}

.kb-desc {
  margin: 14px 0;
  line-height: 1.7;
}

.kb-btn {
  width: 100%;
}

.empty-card {
  padding: 12px;
}

.empty-tip {
  padding: 32px 0;
  text-align: center;
  color: #a8abb2;
  font-size: 13px;
}

@media (max-width: 900px) {
  .grid-2 {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 520px) {
  .donut-row {
    flex-direction: column;
    align-items: center;
  }

  .legend {
    width: 100%;
  }

  .page-head {
    align-items: flex-start;
  }
}
</style>
