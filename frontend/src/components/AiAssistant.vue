<script setup>
import { computed, nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import { aiApi } from '../api'
import { categoryLabel } from '../utils/dict'

const props = defineProps({
  ticketNo: { type: String, default: '' }
})
const emit = defineEmits(['created'])

const router = useRouter()
const visible = ref(false)
const input = ref('')
const sending = ref(false)
const messages = ref([])
const sessionId = ref(genId())
const listRef = ref()

const drawerSize = computed(() => (window.innerWidth < 640 ? '92%' : '420px'))

const chips = computed(() => {
  const base = [
    '我的电脑连不上公司 WiFi，帮我建个单',
    '我提交的工单处理到哪了？',
    '打印机不出纸怎么处理？'
  ]
  return props.ticketNo ? [`查询 ${props.ticketNo} 的处理进度`, ...base] : base
})

function genId() {
  const random = globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(16).slice(2)}`
  return random.replace(/-/g, '').slice(0, 32)
}

function open() {
  visible.value = true
  scrollBottom()
}

async function scrollBottom() {
  await nextTick()
  const el = listRef.value
  if (el) {
    el.scrollTop = el.scrollHeight
  }
}

const toolResult = (data) => data?.toolCall?.result || {}
const isCreated = (data) =>
  data?.toolCall?.name === 'create_ticket' && data?.toolCall?.success && !data?.degraded

/** 降级提示按场景区分，避免「已创建」和「服务不可用」同时出现 */
function degradedInfo(data) {
  if (!data?.degraded) {
    return null
  }
  if (data.toolCall?.name === 'create_ticket') {
    return {
      title: '工单未创建',
      description: '工单系统暂时不可用，本次没有写入数据库，请稍后重试或点右上角「新建工单」手动提交。'
    }
  }
  if (data.toolCall?.name === 'query_ticket') {
    return {
      title: '查询已降级',
      description: '工单系统暂时不可用，以下结果来自临时缓存，可能不完整，请稍后重试。'
    }
  }
  return {
    title: '已自动降级',
    description: 'AI 服务暂不可用，可稍后重试，或点右上角「新建工单」手动提交。'
  }
}

const categoryType = {
  NETWORK: 'primary',
  HARDWARE: 'warning',
  SOFTWARE: 'success',
  ACCOUNT: 'danger',
  OTHER: 'info'
}

const sourceTag = (category) => categoryType[category] || 'info'
const sourceScore = (score) => `${Math.round((Number(score) || 0) * 100)}%`

function openTicket(data) {
  const id = toolResult(data).id
  if (!id) {
    return
  }
  visible.value = false
  router.push(`/tickets/${id}`)
}

async function send(text) {
  const content = (text ?? input.value).trim()
  if (!content || sending.value) {
    return
  }
  input.value = ''
  messages.value.push({ role: 'user', text: content })
  sending.value = true
  scrollBottom()

  try {
    const res = await aiApi.chat({ message: content, sessionId: sessionId.value })
    const data = res.data || {}
    messages.value.push({ role: 'assistant', text: data.reply || '（没有收到回复）', data })
    if (data.sessionId) {
      sessionId.value = data.sessionId
    }
    if (isCreated(data)) {
      emit('created')
    }
  } catch (error) {
    messages.value.push({ role: 'assistant', text: `请求失败：${error.message}`, error: true })
  } finally {
    sending.value = false
    scrollBottom()
  }
}
</script>

<template>
  <div class="ai-assistant">
    <el-button class="ai-fab" type="primary" circle @click="open">
      <span class="fab-text">AI</span>
    </el-button>

    <el-drawer v-model="visible" :size="drawerSize" title="AI 运维助手" append-to-body>
      <div class="ai-body">
        <div ref="listRef" class="messages">
          <div v-if="!messages.length" class="intro">
            <div class="intro-title">你好，我是 IT 运维智能助手</div>
            <div class="intro-desc">描述故障可自动创建工单，也可以查询工单处理进度。</div>
            <div class="chips">
              <el-tag v-for="chip in chips" :key="chip" class="chip" effect="plain" @click="send(chip)">
                {{ chip }}
              </el-tag>
            </div>
          </div>

          <div v-for="(item, index) in messages" :key="index" class="msg" :class="item.role">
            <div class="avatar">{{ item.role === 'user' ? '我' : 'AI' }}</div>
            <div class="bubble-wrap">
              <div class="bubble" :class="{ error: item.error }">{{ item.text }}</div>

              <el-alert
                v-if="degradedInfo(item.data)"
                v-bind="degradedInfo(item.data)"
                class="degraded"
                type="warning"
                :closable="false"
                show-icon
              />

              <el-collapse v-if="item.data?.steps?.length" class="trace">
                <el-collapse-item title="执行轨迹" :name="index">
                  <div v-if="item.data.intent" class="trace-row">
                    <span class="trace-label">意图</span>
                    <span>
                      {{ item.data.intent.intent }}（{{ item.data.intent.source }}）·
                      {{ item.data.intent.reason }}
                    </span>
                  </div>
                  <div v-for="step in item.data.steps" :key="step.step" class="trace-row">
                    <span class="trace-label">{{ step.step }}. {{ step.name }}</span>
                    <span>{{ step.detail }} · {{ step.elapsed_ms }}ms</span>
                  </div>
                </el-collapse-item>
              </el-collapse>

              <div v-if="isCreated(item.data)" class="created">
                <el-tag type="success" effect="light">已创建 {{ toolResult(item.data).ticket_no }}</el-tag>
                <el-button link type="primary" @click="openTicket(item.data)">查看工单</el-button>
              </div>

              <div v-if="item.data?.sources?.length" class="sources">
                <el-collapse>
                  <el-collapse-item :title="`引用来源 ${item.data.sources.length} 条`" :name="`source-${index}`">
                    <div v-for="(src, srcIndex) in item.data.sources" :key="srcIndex" class="source-item">
                      <div class="source-head">
                        <span class="source-title">{{ src.title }}</span>
                        <el-tag size="small" effect="plain" :type="sourceTag(src.category)">
                          {{ categoryLabel(src.category) }}
                        </el-tag>
                        <span class="source-score">相似度 {{ sourceScore(src.score) }}</span>
                      </div>
                      <div class="source-text">{{ src.content }}</div>
                    </div>
                    <div v-if="item.data.kbMode === 'memory'" class="source-note">
                      Milvus 不可用，本条回答来自内存向量检索的降级结果。
                    </div>
                  </el-collapse-item>
                </el-collapse>
              </div>
            </div>
          </div>

          <div v-if="sending" class="msg assistant">
            <div class="avatar">AI</div>
            <div class="bubble typing">正在思考…</div>
          </div>
        </div>

        <div class="composer">
          <el-input
            v-model="input"
            type="textarea"
            :rows="2"
            maxlength="1000"
            resize="none"
            placeholder="描述故障或提问，Enter 发送，Shift+Enter 换行"
            @keydown.enter.exact.prevent="send()"
          />
          <div class="composer-actions">
            <span class="hint">{{ props.ticketNo ? `上下文：${props.ticketNo}` : 'AI 生成内容仅供参考' }}</span>
            <el-button type="primary" :loading="sending" :disabled="!input.trim()" @click="send()">发送</el-button>
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.ai-fab {
  position: fixed;
  right: 28px;
  bottom: 32px;
  width: 52px;
  height: 52px;
  z-index: 2000;
  border: none;
  background: linear-gradient(135deg, #2d5f8b, #3f8fb8);
  box-shadow: 0 8px 20px rgba(45, 95, 139, 0.35);
}

.ai-fab:hover {
  background: linear-gradient(135deg, #346a9c, #4a9ac4);
}

.fab-text {
  font-size: 14px;
  font-weight: 700;
  letter-spacing: 0.5px;
}

.ai-body {
  height: 100%;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.messages {
  flex: 1;
  overflow-y: auto;
  padding-right: 4px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.intro {
  background: #f4f8fc;
  border: 1px solid #e1ecf5;
  border-radius: 10px;
  padding: 16px;
}

.intro-title {
  font-size: 15px;
  font-weight: 600;
  color: #1f2d3d;
  margin-bottom: 6px;
}

.intro-desc {
  font-size: 13px;
  color: #8492a6;
  line-height: 1.6;
}

.chips {
  margin-top: 12px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chip {
  cursor: pointer;
  max-width: 100%;
  white-space: normal;
  height: auto;
  line-height: 1.5;
  padding: 5px 10px;
}

.chip:hover {
  color: #2d5f8b;
  border-color: #3f8fb8;
}

.msg {
  display: flex;
  gap: 8px;
  align-items: flex-start;
}

.msg.user {
  flex-direction: row-reverse;
}

.avatar {
  flex: 0 0 28px;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, #2d5f8b, #3f8fb8);
}

.msg.user .avatar {
  background: #909399;
}

.bubble-wrap {
  max-width: 82%;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.bubble {
  white-space: pre-wrap;
  line-height: 1.7;
  font-size: 14px;
  padding: 10px 12px;
  border-radius: 10px;
  background: #f4f6f9;
  color: #303133;
  word-break: break-word;
}

.msg.user .bubble {
  background: #2d5f8b;
  color: #fff;
}

.bubble.error {
  background: #fef0f0;
  color: #c45656;
}

.bubble.typing {
  color: #8492a6;
}

.degraded {
  padding: 6px 10px;
}

.trace {
  border: none;
}

.trace :deep(.el-collapse-item__header) {
  height: 30px;
  font-size: 12px;
  color: #8492a6;
  background: transparent;
  border-bottom: none;
}

.trace :deep(.el-collapse-item__wrap) {
  background: transparent;
  border-bottom: none;
}

.trace :deep(.el-collapse-item__content) {
  font-size: 12px;
  color: #606266;
  padding-bottom: 4px;
}

.trace-row {
  display: flex;
  gap: 8px;
  line-height: 1.6;
  padding: 2px 0;
}

.trace-label {
  flex: 0 0 auto;
  color: #2d5f8b;
  font-weight: 600;
}

.created {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sources {
  border: 1px solid #e6eef6;
  border-radius: 8px;
  background: #f8fbfd;
  padding: 0 10px;
}

.sources :deep(.el-collapse-item__header) {
  height: 32px;
  font-size: 12px;
  color: #2d5f8b;
  background: transparent;
  border-bottom: none;
}

.sources :deep(.el-collapse-item__wrap) {
  background: transparent;
  border-bottom: none;
}

.sources :deep(.el-collapse-item__content) {
  padding-bottom: 8px;
}

.source-item {
  padding: 8px 0;
  border-top: 1px dashed #e6eef6;
}

.source-item:first-child {
  border-top: none;
}

.source-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.source-title {
  font-size: 13px;
  font-weight: 600;
  color: #1f2d3d;
}

.source-score {
  font-size: 12px;
  color: #8492a6;
}

.source-text {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.6;
  color: #606266;
  white-space: pre-wrap;
  max-height: 120px;
  overflow-y: auto;
}

.source-note {
  margin-top: 6px;
  font-size: 12px;
  color: #b88230;
}

.composer {
  border-top: 1px solid #ebeef5;
  padding-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.composer-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.hint {
  font-size: 12px;
  color: #a8abb2;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
