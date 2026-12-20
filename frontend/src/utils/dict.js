export const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待处理', type: 'info' },
  { value: 'IN_PROGRESS', label: '处理中', type: 'primary' },
  { value: 'RESOLVED', label: '已解决', type: 'success' },
  { value: 'CLOSED', label: '已关闭', type: 'info' }
]

export const PRIORITY_OPTIONS = [
  { value: 'LOW', label: '低', type: 'info' },
  { value: 'MEDIUM', label: '中', type: 'primary' },
  { value: 'HIGH', label: '高', type: 'warning' },
  { value: 'URGENT', label: '紧急', type: 'danger' }
]

export const CATEGORY_OPTIONS = [
  { value: 'NETWORK', label: '网络' },
  { value: 'HARDWARE', label: '硬件' },
  { value: 'SOFTWARE', label: '软件' },
  { value: 'ACCOUNT', label: '账号' },
  { value: 'OTHER', label: '其他' }
]

export const ROLE_LABELS = {
  ADMIN: '管理员',
  AGENT: '运维',
  EMPLOYEE: '员工'
}

const find = (options, value) => options.find((item) => item.value === value)

export const statusLabel = (value) => find(STATUS_OPTIONS, value)?.label || value

export const statusType = (value) => find(STATUS_OPTIONS, value)?.type || 'info'

export const priorityLabel = (value) => find(PRIORITY_OPTIONS, value)?.label || value

export const priorityType = (value) => find(PRIORITY_OPTIONS, value)?.type || 'info'

export const categoryLabel = (value) => find(CATEGORY_OPTIONS, value)?.label || value

export const roleLabel = (value) => ROLE_LABELS[value] || value
