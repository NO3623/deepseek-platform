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
        <el-tab-pane label="用户与访问链接" name="users">
          <div class="toolbar">
            <el-button type="primary" size="small" @click="createDialog = true">新建用户</el-button>
            <el-button size="small" @click="refreshAll">刷新</el-button>
          </div>
          <el-table :data="users" size="small" border>
            <el-table-column label="用户" min-width="220">
              <template #default="{ row }">
                <strong>{{ row.user.displayName }}</strong>
                <div class="muted">{{ row.user.id }}</div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">{{ row.user.status }}</template>
            </el-table-column>
            <el-table-column label="并发" width="70">
              <template #default="{ row }">{{ row.user.maxConcurrent }}</template>
            </el-table-column>
            <el-table-column label="有效链接" width="90">
              <template #default="{ row }">{{ row.activeTokens }}</template>
            </el-table-column>
            <el-table-column label="会话" width="70">
              <template #default="{ row }">{{ row.sessions }}</template>
            </el-table-column>
            <el-table-column label="操作" width="210">
              <template #default="{ row }">
                <el-button link size="small" @click="issueToken(row.user)">新建链接</el-button>
                <el-button link size="small" @click="loadTokens(row.user)">查看链接</el-button>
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
        <el-form-item label="最大并发">
          <el-input-number v-model="newUser.maxConcurrent" :min="1" :max="8" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" @click="createUser">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="linkDialog" title="访问链接" width="620px" @closed="newLink = ''">
      <template v-if="newLink">
        <p class="muted">链接只显示一次，请立即复制给用户。用户打开后会自动写入 Cookie。</p>
        <el-input v-model="newLink" readonly>
          <template #append>
            <el-button @click="copyLink">复制</el-button>
          </template>
        </el-input>
      </template>
      <p v-else class="muted">
        出于安全考虑，历史链接无法回显。需要新链接时请点击对应用户的“新建链接”。
      </p>
      <div v-if="tokenRows.length" class="token-list">
        <div v-for="row in tokenRows" :key="row.id" class="token-row">
          <span class="mono">{{ row.prefix }}…</span>
          <span class="muted">{{ row.label || '未命名' }}</span>
          <span class="muted">{{ formatTime(row.createdAt) }}</span>
          <el-tag :type="row.revoked ? 'info' : 'success'" size="small">{{ row.revoked ? '已撤销' : '有效' }}</el-tag>
          <el-button v-if="!row.revoked" link size="small" type="danger" @click="revoke(row.id)">撤销</el-button>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'

const token = ref(localStorage.getItem('dsh_admin_token') || '')
const tokenInput = ref('')
const tab = ref('users')
const users = ref([])
const sessions = ref([])
const audit = ref([])
const stats = ref({})
const createDialog = ref(false)
const linkDialog = ref(false)
const newLink = ref('')
const tokenRows = ref([])
const activeUser = ref(null)
const newUser = reactive({ displayName: '', maxConcurrent: 2 })
const llmStatus = ref({})
const llmSaving = ref(false)
const llmForm = reactive({ apiKey: '', upstream: '' })

onMounted(() => {
  if (token.value) refreshAll()
})

function enter() {
  if (!tokenInput.value.trim()) return
  token.value = tokenInput.value.trim()
  localStorage.setItem('dsh_admin_token', token.value)
  refreshAll()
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
      localStorage.removeItem('dsh_admin_token')
    } else {
      ElMessage.error(e.message)
    }
    throw e
  }
}

async function loadUsers() {
  users.value = await guard(api.adminUsers(token.value))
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
  const created = await guard(api.adminCreateUser(token.value, { ...newUser }))
  createDialog.value = false
  newUser.displayName = ''
  newUser.maxConcurrent = 2
  newLink.value = `${window.location.origin}${created.entryPath}`
  tokenRows.value = []
  linkDialog.value = true
  await loadUsers()
}

async function issueToken(user) {
  const created = await guard(api.adminIssueToken(token.value, user.id, '新访问链接'))
  activeUser.value = user
  newLink.value = `${window.location.origin}${created.entryPath}`
  linkDialog.value = true
  await loadTokens(user)
}

async function loadTokens(user) {
  activeUser.value = user
  tokenRows.value = await guard(api.adminTokens(token.value, user.id))
  if (!linkDialog.value) {
    newLink.value = ''
    linkDialog.value = true
  }
}

async function revoke(id) {
  await guard(api.adminRevokeToken(token.value, id))
  if (activeUser.value) await loadTokens(activeUser.value)
  await loadUsers()
}

async function copyLink() {
  try {
    await navigator.clipboard.writeText(newLink.value)
    ElMessage.success('已复制')
  } catch (e) {
    ElMessage.warning('请手动复制')
  }
}

function formatTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN') : ''
}
</script>

<style scoped>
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
</style>
