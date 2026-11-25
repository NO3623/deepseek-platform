<template>
  <div class="admin-page">
    <header class="topbar">
      <div class="brand">
        <span class="brand-mark">DS</span>
        <div class="brand-text">
          <strong>平台管理后台</strong>
          <small>Users · Sessions · Audit</small>
        </div>
      </div>
      <div class="topbar-center"></div>
      <div class="topbar-right">
        <el-button v-if="token" link class="admin-logout" @click="exitAdmin">退出管理</el-button>
        <router-link to="/" class="admin-link">返回工作台</router-link>
      </div>
    </header>

    <div v-if="!token" class="login-wall">
      <el-card class="login-card">
        <h3>输入管理令牌</h3>
        <p class="muted">对应环境变量 PLATFORM_ADMIN_TOKEN</p>
        <el-input v-model="tokenInput" type="password" show-password placeholder="Admin Token" @keyup.enter="enter" />
        <el-button type="primary" class="login-btn" @click="enter">进入</el-button>
      </el-card>
    </div>

    <main v-else class="admin-body">
      <div class="stat-row">
        <div class="stat-card"><span>用户</span><strong>{{ stats.users ?? '-' }}</strong></div>
        <div class="stat-card"><span>会话</span><strong>{{ stats.sessions ?? '-' }}</strong></div>
        <div class="stat-card"><span>运行中</span><strong>{{ stats.running ?? '-' }}</strong></div>
        <div class="stat-card"><span>事件总数</span><strong>{{ stats.events ?? '-' }}</strong></div>
      </div>

      <el-tabs v-model="tab" class="admin-tabs">
        <el-tab-pane label="用户与账号" name="users">
          <div class="toolbar">
            <el-button type="primary" size="small" @click="createDialog = true">新建用户</el-button>
            <el-button size="small" @click="refreshAll">刷新</el-button>
          </div>
          <el-table :data="users" size="small" border>
            <el-table-column label="用户" min-width="220">
              <template #default="{ row }">
                <el-button link type="primary" @click="openUsage(row.user)">
                  {{ row.user.displayName }}
                </el-button>
                <div class="muted">{{ row.user.id }}</div>
              </template>
            </el-table-column>
            <el-table-column label="登录账号" min-width="150">
              <template #default="{ row }">
                <span>{{ row.user.username || '尚未设置' }}</span>
                <div v-if="row.user.mustChangePassword" class="muted">首次登录需改密</div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.user.status === 'ACTIVE' ? 'success' : 'info'" size="small">
                  {{ row.user.status === 'ACTIVE' ? '正常' : '已停用' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="并发" width="70">
              <template #default="{ row }">{{ row.user.maxConcurrent }}</template>
            </el-table-column>
            <el-table-column label="会话" width="70">
              <template #default="{ row }">{{ row.sessions }}</template>
            </el-table-column>
            <el-table-column label="近30天 Token" width="130" align="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openUsage(row.user)">
                  {{ formatTokens(row.tokenUsage30d || 0) }}
                </el-button>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="190" fixed="right">
              <template #default="{ row }">
                <el-button link size="small" @click="openCredentialReset(row.user)">
                  {{ row.user.username ? '重置密码' : '设置账号' }}
                </el-button>
                <el-button
                  link
                  size="small"
                  :type="row.user.status === 'ACTIVE' ? 'danger' : 'success'"
                  @click="toggleUserStatus(row.user)"
                >
                  {{ row.user.status === 'ACTIVE' ? '停用' : '启用' }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="会话" name="sessions">
          <div class="toolbar">
            <el-button size="small" @click="loadSessions">刷新</el-button>
          </div>
          <el-table :data="sessions" size="small" border>
            <el-table-column prop="title" label="标题" min-width="180" />
            <el-table-column prop="user" label="用户" width="120" />
            <el-table-column prop="model" label="模型" width="130" />
            <el-table-column prop="status" label="状态" width="110" />
            <el-table-column label="最后活动" width="170">
              <template #default="{ row }">{{ formatTime(row.lastActiveAt) }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="平台 Key" name="llm">
          <div class="llm-panel">
            <div class="llm-status">
              <el-tag :type="llmStatus.configured ? 'success' : 'danger'" size="small">
                {{ llmStatus.configured ? '已配置' : '未配置' }}
              </el-tag>
              <span class="muted">当前 Key：{{ llmStatus.keyHint || '无' }}</span>
              <span class="muted">上游：{{ llmStatus.upstream || '-' }}</span>
              <el-button size="small" @click="loadLlm">刷新</el-button>
            </div>
            <p v-if="llmStatus.error" class="muted">{{ llmStatus.error }}</p>
            <el-form label-width="110px" class="llm-form">
              <el-form-item label="新的 API Key">
                <el-input v-model="llmForm.apiKey" type="password" show-password
                          placeholder="sk-...（留空则不变）" />
              </el-form-item>
              <el-form-item label="上游地址">
                <el-input v-model="llmForm.upstream" placeholder="https://api.deepseek.com/anthropic" />
              </el-form-item>
              <el-form-item>
                <el-button type="primary" size="small" :loading="llmSaving" @click="saveLlm">保存</el-button>
              </el-form-item>
            </el-form>
            <p class="muted">Key 只保存在 llm-proxy 进程内存中，不会返回浏览器。重启后回落到环境变量。</p>
          </div>
        </el-tab-pane>

        <el-tab-pane label="审计日志" name="audit">
          <div class="toolbar">
            <el-button size="small" @click="loadAudit">刷新</el-button>
          </div>
          <el-table :data="audit" size="small" border height="520">
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column prop="action" label="动作" width="160" />
            <el-table-column prop="target" label="对象" min-width="180" />
            <el-table-column prop="detail" label="详情" min-width="160" />
            <el-table-column prop="ip" label="IP" width="130" />
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </main>

    <el-dialog v-model="createDialog" title="新建用户" width="420px">
      <el-form label-width="80px">
        <el-form-item label="名称">
          <el-input v-model="newUser.displayName" placeholder="例如：张三" />
        </el-form-item>
        <el-form-item label="用户名">
          <el-input v-model="newUser.username" autocomplete="off" placeholder="3–64 位字母、数字或 . _ -" />
        </el-form-item>
        <el-form-item label="最大并发">
          <el-input-number v-model="newUser.maxConcurrent" :min="1" :max="8" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" @click="createUser">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="credentialDialog"
      :title="temporaryPassword ? '临时登录凭据' : '设置 / 重置用户账号'"
      width="min(540px, 92vw)"
      @closed="clearCredentialDialog"
    >
      <template v-if="!temporaryPassword">
        <p class="muted">
          {{ credentialUser?.username ? '重置后旧登录会话将失效。' : '为该用户设置唯一用户名。' }}
          用户下次登录必须设置自己的新密码。
        </p>
        <el-form label-position="top">
          <el-form-item label="用户名">
            <el-input v-model="credentialUsername" autocomplete="off" placeholder="3–64 位字母、数字或 . _ -" />
          </el-form-item>
        </el-form>
      </template>
      <template v-else>
        <el-alert
          class="credential-alert"
          type="warning"
          :closable="false"
          title="临时密码只显示一次，请通过安全渠道交给用户。首次登录后必须立即修改。"
        />
        <el-form label-position="top">
          <el-form-item label="用户名">
            <el-input :model-value="credentialUsername" readonly />
          </el-form-item>
          <el-form-item label="临时密码">
            <el-input :model-value="temporaryPassword" type="password" show-password readonly>
              <template #append>
                <el-button @click="copyTemporaryCredentials">复制</el-button>
              </template>
            </el-input>
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="credentialDialog = false">关闭</el-button>
        <el-button
          v-if="!temporaryPassword"
          type="primary"
          :loading="credentialSaving"
          @click="issueTemporaryPassword"
        >
          生成临时密码
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="usageDialog"
      :title="`${usageUser?.displayName || '用户'} · Token 用量`"
      width="min(960px, 94vw)"
      destroy-on-close
    >
      <div class="usage-toolbar">
        <div>
          <strong>{{ usageUser?.displayName }}</strong>
          <span class="muted">每日上游 usage 汇总</span>
        </div>
        <el-radio-group v-model="usageDays" size="small" @change="loadUsage">
          <el-radio-button :value="30">近30天</el-radio-button>
          <el-radio-button :value="180">近6个月</el-radio-button>
        </el-radio-group>
      </div>
      <div v-if="usageLoading" class="usage-empty">正在加载用量…</div>
      <template v-else-if="usageTrend">
        <div class="usage-summary">
          <div class="usage-metric total">
            <span>总 Token</span>
            <strong>{{ formatTokens(usageTrend.totalTokens) }}</strong>
          </div>
          <div class="usage-metric">
            <span>输入 Token</span>
            <strong>{{ formatTokens(usageTrend.inputTokens) }}</strong>
          </div>
          <div class="usage-metric">
            <span>输出 Token</span>
            <strong>{{ formatTokens(usageTrend.outputTokens) }}</strong>
          </div>
          <div class="usage-metric">
            <span>缓存读 / 写</span>
            <strong>{{ formatTokens(usageTrend.cacheReadInputTokens + usageTrend.cacheCreationInputTokens) }}</strong>
          </div>
          <div class="usage-metric">
            <span>请求数</span>
            <strong>{{ formatTokens(usageTrend.requests) }}</strong>
          </div>
        </div>
        <div class="usage-chart-wrap">
          <div v-if="!usageTrend.requests" class="usage-chart-empty">所选时间范围内暂无 Token 使用记录</div>
          <svg v-else class="usage-chart" viewBox="0 0 900 280" role="img" aria-label="每日 Token 使用趋势">
            <g v-for="tick in usageChartTicks" :key="tick.value">
              <line x1="66" :y1="tick.y" x2="884" :y2="tick.y" class="chart-grid" />
              <text x="56" :y="tick.y + 4" text-anchor="end" class="chart-axis-label">
                {{ formatTokens(tick.value) }}
              </text>
            </g>
            <polyline :points="usageChartPolyline" class="chart-line" />
            <g v-for="point in usageChartPoints" :key="point.date">
              <circle :cx="point.x" :cy="point.y" r="2.6" class="chart-point">
                <title>{{ point.date }} · {{ formatTokens(point.totalTokens) }} tokens</title>
              </circle>
            </g>
            <g v-for="label in usageChartLabels" :key="label.date">
              <text :x="label.x" y="265" text-anchor="middle" class="chart-axis-label">{{ label.label }}</text>
            </g>
          </svg>
        </div>
        <p class="usage-footnote">
          按北京时间自然日汇总。总量 = 输入 + 输出 + 缓存读取 + 缓存写入 Token；只统计上游响应中返回了 usage 的成功请求。
        </p>
      </template>
      <div v-else class="usage-empty">暂无用量数据</div>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'

try {
  localStorage.removeItem('dsh_admin_token')
} catch {
  // Ignore storage restrictions; admin tokens are never migrated into persistent storage.
}
const token = ref(sessionStorage.getItem('dsh_admin_token') || '')
const tokenInput = ref('')
const tab = ref('users')
const users = ref([])
const sessions = ref([])
const audit = ref([])
const stats = ref({})
const createDialog = ref(false)
const credentialDialog = ref(false)
const credentialUser = ref(null)
const credentialUsername = ref('')
const temporaryPassword = ref('')
const credentialSaving = ref(false)
const newUser = reactive({ displayName: '', username: '', maxConcurrent: 2 })
const llmStatus = ref({})
const llmSaving = ref(false)
const llmForm = reactive({ apiKey: '', upstream: '' })
const usageDialog = ref(false)
const usageUser = ref(null)
const usageDays = ref(30)
const usageTrend = ref(null)
const usageLoading = ref(false)

const usageChartMax = computed(() => Math.max(
  1,
  ...(usageTrend.value?.points || []).map((point) => point.totalTokens || 0)
))
const usageChartPoints = computed(() => {
  const points = usageTrend.value?.points || []
  const left = 66
  const right = 884
  const top = 20
  const bottom = 230
  const max = usageChartMax.value
  return points.map((point, index) => ({
    ...point,
    x: points.length <= 1 ? (left + right) / 2 : left + index * (right - left) / (points.length - 1),
    y: bottom - ((point.totalTokens || 0) / max) * (bottom - top)
  }))
})
const usageChartPolyline = computed(() => usageChartPoints.value
  .map((point) => `${point.x},${point.y}`)
  .join(' '))
const usageChartTicks = computed(() => Array.from({ length: 5 }, (_, index) => {
  const value = usageChartMax.value * (4 - index) / 4
  return { value, y: 20 + index * 52.5 }
}))
const usageChartLabels = computed(() => {
  const points = usageChartPoints.value
  if (!points.length) return []
  const indexes = [...new Set([0, Math.floor((points.length - 1) / 3),
    Math.floor((points.length - 1) * 2 / 3), points.length - 1])]
  return indexes.map((index) => ({
    x: points[index].x,
    date: points[index].date,
    label: shortDate(points[index].date)
  }))
})

onMounted(() => {
  if (token.value) refreshAll()
})

function enter() {
  if (!tokenInput.value.trim()) return
  token.value = tokenInput.value.trim()
  sessionStorage.setItem('dsh_admin_token', token.value)
  refreshAll()
}

function exitAdmin() {
  sessionStorage.removeItem('dsh_admin_token')
  token.value = ''
  tokenInput.value = ''
  users.value = []
  sessions.value = []
  audit.value = []
  stats.value = {}
  llmStatus.value = {}
  llmForm.apiKey = ''
}

async function refreshAll() {
  await Promise.allSettled([loadUsers(), loadStats(), loadSessions(), loadAudit(), loadLlm()])
}

async function guard(promise) {
  try {
    return await promise
  } catch (e) {
    if (e.status === 403) {
      ElMessage.error('管理令牌无效')
      token.value = ''
      sessionStorage.removeItem('dsh_admin_token')
    } else {
      ElMessage.error(e.message)
    }
    throw e
  }
}

async function loadUsers() {
  users.value = await guard(api.adminUsers(token.value))
}

async function openUsage(user) {
  usageUser.value = user
  usageDays.value = 30
  usageTrend.value = null
  usageDialog.value = true
  await loadUsage()
}

async function loadUsage() {
  if (!usageUser.value) return
  usageLoading.value = true
  try {
    usageTrend.value = await guard(api.adminUserUsage(
      token.value, usageUser.value.id, usageDays.value
    ))
  } catch {
    usageTrend.value = null
  } finally {
    usageLoading.value = false
  }
}

async function loadStats() {
  stats.value = await guard(api.adminStats(token.value))
}

async function loadSessions() {
  sessions.value = await guard(api.adminSessions(token.value))
}

async function loadAudit() {
  audit.value = await guard(api.adminAudit(token.value))
}

async function loadLlm() {
  llmStatus.value = await guard(api.adminLlmStatus(token.value))
  if (!llmForm.upstream && llmStatus.value.upstream) {
    llmForm.upstream = llmStatus.value.upstream
  }
}

async function saveLlm() {
  if (!llmForm.apiKey && !llmForm.upstream) {
    ElMessage.warning('请填写新的 Key 或上游地址')
    return
  }
  llmSaving.value = true
  try {
    llmStatus.value = await guard(api.adminUpdateLlm(token.value, { ...llmForm }))
    llmForm.apiKey = ''
    ElMessage.success('已更新平台 Key 配置')
  } finally {
    llmSaving.value = false
  }
}

async function createUser() {
  if (!newUser.displayName.trim()) {
    ElMessage.warning('请填写名称')
    return
  }
  if (!newUser.username.trim()) {
    ElMessage.warning('请填写用户名')
    return
  }
  const created = await guard(api.adminCreateUser(token.value, { ...newUser }))
  createDialog.value = false
  newUser.displayName = ''
  newUser.username = ''
  newUser.maxConcurrent = 2
  credentialUser.value = created.user
  credentialUsername.value = created.user.username
  temporaryPassword.value = created.temporaryPassword
  credentialDialog.value = true
  ElMessage.success('用户已创建，请安全交付临时密码')
  await loadUsers()
}

function openCredentialReset(user) {
  credentialUser.value = user
  credentialUsername.value = user.username || ''
  temporaryPassword.value = ''
  credentialDialog.value = true
}

async function issueTemporaryPassword() {
  if (!credentialUser.value || credentialSaving.value) return
  if (!credentialUsername.value.trim()) {
    ElMessage.warning('请填写用户名')
    return
  }
  credentialSaving.value = true
  try {
    const result = await guard(api.adminResetCredentials(
      token.value, credentialUser.value.id, { username: credentialUsername.value.trim() }
    ))
    credentialUser.value = result.user
    credentialUsername.value = result.user.username
    temporaryPassword.value = result.temporaryPassword
    ElMessage.success('临时密码已生成，旧登录会话已失效')
    await loadUsers()
  } finally {
    credentialSaving.value = false
  }
}

async function toggleUserStatus(user) {
  const disabling = user.status === 'ACTIVE'
  try {
    await ElMessageBox.confirm(
      disabling
        ? `停用 ${user.displayName} 后将立即撤销其现有登录会话。`
        : `确定重新启用 ${user.displayName}？`,
      disabling ? '停用用户' : '启用用户',
      { type: 'warning', confirmButtonText: disabling ? '停用' : '启用', cancelButtonText: '取消' }
    )
    await guard(api.adminSetUserStatus(token.value, user.id, disabling ? 'DISABLED' : 'ACTIVE'))
    await loadUsers()
    ElMessage.success(disabling ? '用户已停用' : '用户已启用')
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '更新用户状态失败')
  }
}

async function copyTemporaryCredentials() {
  try {
    await navigator.clipboard.writeText(`用户名：${credentialUsername.value}\n临时密码：${temporaryPassword.value}`)
    ElMessage.success('账号凭据已复制')
  } catch {
    ElMessage.warning('请手动复制账号和临时密码')
  }
}

function clearCredentialDialog() {
  credentialUser.value = null
  credentialUsername.value = ''
  temporaryPassword.value = ''
}

function formatTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN') : ''
}

function shortDate(value) {
  if (!value) return ''
  const date = new Date(`${value}T00:00:00+08:00`)
  return Number.isNaN(date.getTime())
    ? value
    : date.toLocaleDateString('zh-CN', { month: '2-digit', day: '2-digit' })
}

function formatTokens(value) {
  return new Intl.NumberFormat('zh-CN').format(value || 0)
}
</script>

<style scoped>
.topbar-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.admin-logout {
  color: var(--text-dim);
  font-size: 11.5px;
}

.admin-logout:hover {
  color: var(--accent-strong);
}

.admin-page {
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--bg);
}

.admin-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 18px 24px 32px;
}

.stat-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.stat-card {
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.stat-card span {
  color: var(--text-dim);
  font-size: 12px;
}

.stat-card strong {
  font-size: 24px;
  font-weight: 600;
}

.toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.admin-tabs :deep(.el-tabs__header) {
  margin-bottom: 20px !important;
}

.usage-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.usage-toolbar > div {
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.usage-summary {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 16px;
}

.usage-metric {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  padding: 11px 12px;
  border: 1px solid var(--border-soft);
  border-radius: 9px;
  background: var(--panel-2);
}

.usage-metric span {
  color: var(--text-dim);
  font-size: 10.5px;
}

.usage-metric strong {
  overflow: hidden;
  color: var(--heading);
  font-size: 16px;
  font-variant-numeric: tabular-nums;
  text-overflow: ellipsis;
}

.usage-metric.total {
  border-color: rgba(99, 91, 255, 0.25);
  background: rgba(99, 91, 255, 0.06);
}

.usage-metric.total strong {
  color: var(--accent-strong);
}

.usage-chart-wrap {
  position: relative;
  min-height: 230px;
  padding: 10px 8px 2px;
  border: 1px solid var(--border-soft);
  border-radius: 10px;
  background: #fff;
}

.usage-chart {
  display: block;
  width: 100%;
  height: 280px;
  overflow: visible;
}

.chart-grid {
  stroke: var(--border-soft);
  stroke-width: 1;
}

.chart-axis-label {
  fill: var(--text-dim);
  font-family: var(--mono);
  font-size: 10px;
}

.chart-line {
  fill: none;
  stroke: var(--accent);
  stroke-width: 2.5;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.chart-point {
  fill: #fff;
  stroke: var(--accent);
  stroke-width: 1.5;
}

.usage-chart-empty,
.usage-empty {
  display: grid;
  min-height: 220px;
  place-items: center;
  color: var(--text-dim);
  font-size: 12px;
}

.usage-footnote {
  margin: 10px 0 0;
  color: var(--text-dim);
  font-size: 10.5px;
  line-height: 1.5;
}

.muted {
  color: var(--text-dim);
  font-size: 12px;
}

.login-wall {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.login-card {
  width: 380px;
  background: var(--panel);
  border: 1px solid var(--border);
}

.login-card h3 {
  margin: 0 0 4px;
}

.login-btn {
  width: 100%;
  margin-top: 14px;
}

.token-list {
  margin-top: 14px;
  border-top: 1px solid var(--border-soft);
  padding-top: 10px;
}

.token-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 6px 0;
  font-size: 12px;
}

.mono {
  font-family: var(--mono);
  color: var(--accent-strong);
}

.llm-panel {
  max-width: 720px;
}

.llm-status {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 8px;
  margin-bottom: 12px;
}

.llm-form {
  margin-top: 8px;
}

@media (max-width: 760px) {
  .usage-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .usage-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
