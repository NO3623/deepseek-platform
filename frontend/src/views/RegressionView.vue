<template>
  <div class="module-page">
    <header class="module-head">
      <div>
        <span class="eyebrow">Regression</span>
        <h1>回归测试</h1>
        <p>
          从已归档的测试基线和断言创建执行计划，设置通知方式，并保留每次执行的状态与结果。
          首版执行为 dry-run 安全扫描，不会连接数据库。
        </p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="refreshAll">刷新</el-button>
      </div>
    </header>

    <section class="archive-strip">
      <div class="strip-head">
        <div class="strip-title">
          <h2>归档库</h2>
          <p>归档固定测试要点、断言和工作区测试数据；计划执行前会检查文件变更，标记后仍继续执行。</p>
        </div>
        <div class="strip-tools">
          <el-input
            v-model="archiveSearch"
            class="archive-search"
            size="small"
            placeholder="搜索名称或目标表"
            clearable
          >
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <el-radio-group v-model="archiveView" size="small">
            <el-radio-button value="cards">卡片</el-radio-button>
            <el-radio-button value="table">表格</el-radio-button>
          </el-radio-group>
          <span class="strip-count">
            共 {{ archiveTotal }} 个基线
            <template v-if="archiveSearch.trim()"> · 筛选后 {{ archiveTotal }}</template>
          </span>
        </div>
      </div>

      <div v-if="archiveLoading && !archives.length" class="empty-inline">正在加载归档库…</div>
      <div v-else-if="!archiveTotal" class="empty-inline">
        {{ archiveSearch.trim()
          ? `没有匹配“${archiveSearch.trim()}”的归档。`
          : '还没有归档。请到“智能测试”确认测试要点和断言，并通过只读安全检查后归档。' }}
      </div>
      <template v-else>
        <div v-if="archiveView === 'cards'" class="archive-cards">
          <button
            v-for="archive in archives"
            :key="archive.id"
            type="button"
            class="archive-card"
            :class="{ active: draft?.archiveId === archive.id }"
            @click="chooseArchive(archive.id)"
          >
            <strong>{{ archive.name }}</strong>
            <span>{{ archive.targetTable || '未指定目标表' }}</span>
            <small>{{ archive.pointCount }} 要点 · {{ archive.assertionCount }} 断言</small>
            <small>{{ archive.workspaceFileCount }} 份测试数据/脚本文件</small>
            <small>{{ formatDate(archive.createdAt) }}</small>
          </button>
        </div>
        <el-table
          v-else
          :data="archives"
          size="small"
          class="archive-table"
          :row-class-name="archiveRowClass"
          @row-click="chooseArchive"
        >
          <el-table-column prop="name" label="归档名称" min-width="190" sortable show-overflow-tooltip />
          <el-table-column prop="targetTable" label="目标表" min-width="150" sortable show-overflow-tooltip />
          <el-table-column prop="pointCount" label="要点" width="72" sortable align="right" />
          <el-table-column prop="assertionCount" label="断言" width="72" sortable align="right" />
          <el-table-column prop="workspaceFileCount" label="文件" width="72" sortable align="right" />
          <el-table-column prop="createdAt" label="归档时间" width="132" sortable>
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>

        <div v-if="archiveTotal > archiveSize" class="archive-pagination">
          <el-pagination
            v-model:current-page="archivePage"
            :page-size="archiveSize"
            :total="archiveTotal"
            layout="prev, pager, next"
            background
            small
            @current-change="onArchivePageChange"
          />
        </div>
      </template>
    </section>

    <div class="regression-layout">
      <aside class="plan-list">
        <div class="list-head">
          <div>
            <strong>执行计划</strong>
            <span class="list-count">{{ plans.length }}</span>
          </div>
          <el-button size="small" type="primary" plain @click="startNew">新建</el-button>
        </div>
        <div v-if="!plans.length" class="empty-inline">暂无计划。选择归档后创建第一个计划。</div>
        <button
          v-for="plan in plans"
          :key="plan.id"
          type="button"
          class="plan-item"
          :class="{ active: selectedId === plan.id }"
          @click="selectPlan(plan.id)"
        >
          <div class="plan-line">
            <strong>{{ plan.name }}</strong>
            <span class="plan-dot" :class="{ on: plan.enabled }"></span>
          </div>
          <small>{{ plan.archiveName || '归档已删除' }}</small>
          <small>
            {{ plan.enabled ? (plan.nextRunAt ? `下次 ${formatDateTime(plan.nextRunAt)}` : '仅手动执行') : '已停用' }}
          </small>
        </button>
      </aside>

      <main v-if="draft" class="plan-detail">
        <div class="detail-head">
          <div>
            <h2>{{ selectedId ? '编辑计划' : '新建回归计划' }}</h2>
            <p>{{ selectedId ? '修改后保存；已有执行历史保持不变。' : '选择一个归档基线并设置触发与通知方式。' }}</p>
          </div>
          <el-tag v-if="selectedId" :type="draft.enabled ? 'success' : 'info'" effect="plain">
            {{ draft.enabled ? '已启用' : '已停用' }}
          </el-tag>
        </div>

        <el-form label-position="top" class="form-grid" @submit.prevent="savePlan">
          <el-form-item label="计划名称">
            <el-input v-model="draft.name" maxlength="120" placeholder="例如 销售日报每日回归" />
          </el-form-item>
          <el-form-item label="执行频率">
            <el-select v-model="draft.preset" class="full" @change="onPresetChange">
              <el-option label="仅手动触发" value="manual" />
              <el-option label="每天 02:00" value="daily" />
              <el-option label="每 5 分钟" value="five" />
              <el-option label="自定义 Cron" value="custom" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="draft.preset === 'custom'" label="Cron 表达式（5 或 6 段）" class="span-2">
            <el-input v-model="draft.cronExpression" class="mono-input" placeholder="0 0 2 * * *" />
          </el-form-item>
          <el-form-item label="时区">
            <el-select v-model="draft.timezone" class="full">
              <el-option label="Asia/Shanghai" value="Asia/Shanghai" />
              <el-option label="UTC" value="UTC" />
              <el-option label="Asia/Tokyo" value="Asia/Tokyo" />
            </el-select>
          </el-form-item>
          <el-form-item label="启用状态">
            <div class="switch-row">
              <el-switch v-model="draft.enabled" />
              <span class="module-note">停用后不再自动触发，仍可手动执行。</span>
            </div>
          </el-form-item>
          <el-form-item label="通知方式">
            <el-select v-model="draft.notificationChannel" class="full">
              <el-option label="不通知" value="NONE" />
              <el-option label="Webhook" value="WEBHOOK" />
              <el-option label="邮件" value="EMAIL" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="draft.notificationChannel !== 'NONE'" label="通知目标" class="span-2">
            <el-input
              v-model="draft.notificationTarget"
              :placeholder="notificationPlaceholder"
            />
            <span v-if="selectedPlan?.notificationTargetHint" class="field-hint">
              当前：{{ selectedPlan.notificationTargetHint }}，留空保持不变。
            </span>
          </el-form-item>
        </el-form>

        <p class="module-note plan-note">
          Cron 使用 6 段（秒 分 时 日 月 周），5 段会自动补秒。执行模式固定为 DRY_RUN：
          只校验断言 SQL 是否只读，不连接数据库。邮件通知尚未接入 SMTP，会记录为未配置。
        </p>

        <div class="plan-actions">
          <el-button @click="startNew">重置</el-button>
          <el-button type="primary" :loading="saving" :disabled="!canSave" @click="savePlan">
            {{ selectedId ? '保存修改' : '创建计划' }}
          </el-button>
          <el-button v-if="selectedId" :loading="running" @click="runNow">立即执行</el-button>
          <el-button v-if="selectedId" type="danger" plain @click="removePlan">删除计划</el-button>
        </div>

        <section class="history">
          <div class="history-head">
            <h3>执行历史</h3>
            <span>{{ selectedId ? `${runs.length} 条` : '创建计划后显示' }}</span>
          </div>
          <el-table v-if="selectedId" :data="runs" size="small" empty-text="还没有执行记录">
            <el-table-column label="开始时间" min-width="150">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="触发" width="72">
              <template #default="{ row }">{{ row.triggerType === 'MANUAL' ? '手动' : '定时' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="96">
              <template #default="{ row }">
                <el-tag size="small" :type="runTag(row.status)" effect="plain">
                  {{ statusLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="文件检查" width="116">
              <template #default="{ row }">
                <el-tag
                  v-if="row.workspaceChanges?.changed"
                  size="small"
                  type="warning"
                  effect="plain"
                >
                  发现变更 {{ workspaceChangeCount(row.workspaceChanges) }}
                </el-tag>
                <el-tag
                  v-else-if="row.workspaceChanges?.status === 'CHECKED'"
                  size="small"
                  type="success"
                  effect="plain"
                >
                  无变更
                </el-tag>
                <el-tag
                  v-else-if="row.workspaceChanges?.status === 'BASELINE_NOT_CAPTURED'"
                  size="small"
                  type="info"
                  effect="plain"
                >
                  无历史基线
                </el-tag>
                <el-tag v-else-if="row.workspaceChanges?.status === 'CHECK_FAILED'" size="small" type="warning" effect="plain">
                  检查异常
                </el-tag>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="断言" min-width="138">
              <template #default="{ row }">
                <span :class="{ 'text-danger': row.blocked > 0 }">
                  {{ row.passed }}/{{ row.total }} 通过
                  <template v-if="row.blocked"> · {{ row.blocked }} 拦截</template>
                </span>
              </template>
            </el-table-column>
            <el-table-column label="通知" width="112">
              <template #default="{ row }">{{ notifyLabel(row.notificationStatus) }}</template>
            </el-table-column>
            <el-table-column label="耗时" width="82">
              <template #default="{ row }">{{ duration(row) }}</template>
            </el-table-column>
            <el-table-column label="" width="64" align="right">
              <template #default="{ row }">
                <el-button link size="small" @click="openRun(row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-else class="empty-inline">
            创建计划后，这里会显示每次执行的状态、断言结果和通知投递结果。
          </div>
        </section>
      </main>
    </div>

    <el-dialog v-model="runVisible" title="执行详情" width="min(720px, 92vw)" append-to-body>
      <div v-if="activeRun" class="run-detail">
        <div class="run-summary">
          <div><span>状态</span><strong>{{ statusLabel(activeRun.status) }}</strong></div>
          <div><span>模式</span><strong>{{ activeRun.mode }}</strong></div>
          <div><span>触发</span><strong>{{ activeRun.triggerType === 'MANUAL' ? '手动' : '定时' }}</strong></div>
          <div><span>耗时</span><strong>{{ duration(activeRun) }}</strong></div>
        </div>
        <p class="run-note">dry-run 安全扫描不连接数据库，结果不代表真实数据测试通过。</p>
        <el-alert
          v-if="activeRun.workspaceChanges?.changed"
          class="workspace-change-alert"
          type="warning"
          :closable="false"
          show-icon
          title="归档后工作区文件发生变更；本次执行未被阻断"
          :description="workspaceChangeItems(activeRun.workspaceChanges).join('；')"
        />
        <el-alert
          v-else-if="activeRun.workspaceChanges?.status === 'CHECK_FAILED'"
          class="workspace-change-alert"
          type="warning"
          :closable="false"
          show-icon
          title="无法完成文件变更检查；本次执行仍继续"
          :description="activeRun.workspaceChanges.message"
        />
        <el-alert
          v-else-if="activeRun.workspaceChanges?.status === 'BASELINE_NOT_CAPTURED'"
          class="workspace-change-alert"
          type="info"
          :closable="false"
          show-icon
          title="此归档没有工作区文件基线"
          :description="activeRun.workspaceChanges.message"
        />
        <el-alert
          v-else-if="activeRun.workspaceChanges?.status === 'CHECKED'"
          class="workspace-change-alert"
          type="success"
          :closable="false"
          show-icon
          title="工作区文件与归档基线一致"
        />
        <el-table :data="activeRun.items || []" size="small" empty-text="没有断言明细">
          <el-table-column prop="assertionId" label="断言 ID" min-width="150" show-overflow-tooltip />
          <el-table-column prop="description" label="说明" min-width="210" show-overflow-tooltip />
          <el-table-column prop="risk" label="风险" width="76" />
          <el-table-column label="结论" width="84">
            <template #default="{ row }">
              <el-tag size="small" :type="row.verdict === 'PASS' ? 'success' : 'danger'" effect="plain">
                {{ row.verdict === 'PASS' ? '通过' : '拦截' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="reason" label="原因" min-width="170" show-overflow-tooltip />
        </el-table>
        <div class="run-notify">
          <strong>通知</strong>
          <span>{{ notifyLabel(activeRun.notificationStatus) }}
            <template v-if="activeRun.notificationMessage"> · {{ activeRun.notificationMessage }}</template>
          </span>
        </div>
        <div v-if="activeRun.errorMessage" class="run-error">{{ activeRun.errorMessage }}</div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { api } from '../api'
import { formatDateTime } from '../format'

const archives = ref([])
const plans = ref([])
const runs = ref([])
const draft = ref(null)
const selectedId = ref('')
const loading = ref(false)
const saving = ref(false)
const running = ref(false)

const runVisible = ref(false)
const activeRun = ref(null)

const archiveView = ref('cards')
const archiveSearch = ref('')
const archivePage = ref(1)
const archiveSize = ref(12)
const archiveTotal = ref(0)
const archiveLoading = ref(false)
let archiveSearchTimer = null

const selectedPlan = computed(() => plans.value.find((plan) => plan.id === selectedId.value) || null)
const canSave = computed(() =>
  Boolean(draft.value?.archiveId && draft.value?.name?.trim())
)
const notificationPlaceholder = computed(() =>
  draft.value?.notificationChannel === 'EMAIL'
    ? 'team@example.com'
    : 'https://hooks.example.com/regression'
)

function delay(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

function presetOf(cron) {
  if (!cron) return 'manual'
  if (cron === '0 0 2 * * *') return 'daily'
  if (cron === '0 */5 * * * *') return 'five'
  return 'custom'
}

function fillDraft(plan) {
  draft.value = {
    archiveId: plan.archiveId,
    name: plan.name,
    cronExpression: plan.cronExpression || '',
    timezone: plan.timezone || 'Asia/Shanghai',
    enabled: plan.enabled,
    notificationChannel: plan.notificationChannel || 'NONE',
    notificationTarget: '',
    preset: presetOf(plan.cronExpression)
  }
}

function startNew() {
  selectedId.value = ''
  runs.value = []
  draft.value = {
    archiveId: archives.value[0]?.id || '',
    name: '',
    cronExpression: '',
    timezone: 'Asia/Shanghai',
    enabled: true,
    notificationChannel: 'NONE',
    notificationTarget: '',
    preset: 'manual'
  }
}

function chooseArchive(archiveOrId) {
  const id = typeof archiveOrId === 'string' ? archiveOrId : archiveOrId?.id
  if (draft.value && id) draft.value.archiveId = id
}

function archiveRowClass({ row }) {
  return row.id === draft.value?.archiveId ? 'archive-row-active' : ''
}

function onPresetChange(value) {
  if (!draft.value) return
  if (value === 'manual') draft.value.cronExpression = ''
  if (value === 'daily') draft.value.cronExpression = '0 0 2 * * *'
  if (value === 'five') draft.value.cronExpression = '0 */5 * * * *'
  if (value === 'custom' && !draft.value.cronExpression) {
    draft.value.cronExpression = '0 0 2 * * *'
  }
}

async function loadArchives() {
  archiveLoading.value = true
  try {
    const result = await api.archives({
      q: archiveSearch.value.trim() || undefined,
      page: archivePage.value - 1,
      size: archiveSize.value
    })
    archives.value = result.items
    archiveTotal.value = result.total
    if (result.totalPages > 0 && archivePage.value > result.totalPages) {
      archivePage.value = result.totalPages
      await loadArchives()
    }
  } catch (e) {
    ElMessage.error(e.message || '加载归档库失败')
  } finally {
    archiveLoading.value = false
  }
}

function onArchivePageChange() {
  loadArchives()
}

watch(archiveSearch, () => {
  clearTimeout(archiveSearchTimer)
  archiveSearchTimer = setTimeout(() => {
    archivePage.value = 1
    loadArchives()
  }, 300)
})

async function refreshAll() {
  loading.value = true
  try {
    const [planList] = await Promise.all([api.regressionPlans(), loadArchives()])
    plans.value = planList
    if (selectedId.value) {
      const plan = planList.find((item) => item.id === selectedId.value)
      if (plan) {
        fillDraft(plan)
        await loadRuns()
        return
      }
      selectedId.value = ''
    }
    if (planList.length) {
      await selectPlan(planList[0].id)
    } else {
      startNew()
    }
  } catch (e) {
    ElMessage.error(e.message || '加载回归数据失败')
  } finally {
    loading.value = false
  }
}

async function refreshPlans() {
  plans.value = await api.regressionPlans()
}

async function selectPlan(id) {
  selectedId.value = id
  const plan = plans.value.find((item) => item.id === id)
  if (plan) fillDraft(plan)
  await loadRuns()
}

async function loadRuns() {
  if (!selectedId.value) {
    runs.value = []
    return
  }
  try {
    runs.value = await api.regressionPlanRuns(selectedId.value)
  } catch (e) {
    runs.value = []
    ElMessage.error(e.message || '加载执行历史失败')
  }
}

async function savePlan() {
  if (!draft.value || !canSave.value) {
    ElMessage.warning('请选择归档并填写计划名称')
    return
  }
  saving.value = true
  try {
    const payload = {
      archiveId: draft.value.archiveId,
      name: draft.value.name.trim(),
      cronExpression: draft.value.cronExpression.trim() || null,
      timezone: draft.value.timezone,
      enabled: draft.value.enabled,
      notificationChannel: draft.value.notificationChannel,
      notificationTarget: draft.value.notificationTarget.trim() || null
    }
    let saved
    if (selectedId.value) {
      saved = await api.updateRegressionPlan(selectedId.value, payload)
    } else {
      saved = await api.createRegressionPlan(payload)
    }
    await refreshPlans()
    selectedId.value = saved.id
    fillDraft(saved)
    await loadRuns()
    ElMessage.success('计划已保存')
  } catch (e) {
    ElMessage.error(e.message || '保存计划失败')
  } finally {
    saving.value = false
  }
}

async function runNow() {
  if (!selectedId.value) return
  running.value = true
  try {
    await api.runRegressionPlan(selectedId.value)
    ElMessage.success('已提交执行')
    await loadRuns()
    await pollUntilDone()
  } catch (e) {
    ElMessage.error(e.message || '提交执行失败')
  } finally {
    running.value = false
  }
}

async function pollUntilDone() {
  const deadline = Date.now() + 45_000
  while (Date.now() < deadline && selectedId.value) {
    await delay(1500)
    await loadRuns()
    const pending = runs.value.some((run) => run.status === 'QUEUED' || run.status === 'RUNNING')
    if (!pending) break
  }
  await refreshPlans().catch(() => {})
}

async function removePlan() {
  if (!selectedId.value) return
  try {
    await ElMessageBox.confirm('删除计划会同时删除它的执行历史，确定删除吗？', '删除回归计划', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await api.deleteRegressionPlan(selectedId.value)
    selectedId.value = ''
    await refreshAll()
    ElMessage.success('计划已删除')
  } catch (e) {
    ElMessage.error(e.message || '删除计划失败')
  }
}

async function openRun(row) {
  try {
    activeRun.value = await api.regressionRun(row.id)
    runVisible.value = true
  } catch (e) {
    ElMessage.error(e.message || '加载执行详情失败')
  }
}

function statusLabel(status) {
  return ({
    QUEUED: '排队中',
    RUNNING: '运行中',
    SUCCEEDED: '通过',
    FAILED: '失败',
    CANCELLED: '已取消'
  })[status] || status
}

function runTag(status) {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'FAILED') return 'danger'
  if (status === 'RUNNING' || status === 'QUEUED') return 'warning'
  return 'info'
}

function notifyLabel(status) {
  return ({
    DELIVERED: '已发送',
    FAILED: '发送失败',
    SKIPPED: '未配置',
    NOT_CONFIGURED: '邮件未接入'
  })[status] || status || '-'
}

function duration(run) {
  if (!run.startedAt || !run.finishedAt) return '-'
  const ms = new Date(run.finishedAt).getTime() - new Date(run.startedAt).getTime()
  if (Number.isNaN(ms) || ms < 0) return '-'
  if (ms < 1000) return `${ms} ms`
  return `${(ms / 1000).toFixed(1)} s`
}

function workspaceChangeItems(report) {
  return [
    ...(report?.added || []).map((path) => `新增：${path}`),
    ...(report?.modified || []).map((path) => `修改：${path}`),
    ...(report?.deleted || []).map((path) => `删除：${path}`)
  ]
}

function workspaceChangeCount(report) {
  return (report?.added?.length || 0)
    + (report?.modified?.length || 0)
    + (report?.deleted?.length || 0)
}

function formatDate(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleDateString('zh-CN', { month: '2-digit', day: '2-digit' })
}

onMounted(refreshAll)
onUnmounted(() => clearTimeout(archiveSearchTimer))
</script>

<style scoped>
.archive-strip {
  margin-bottom: 16px;
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: #fff;
  box-shadow: var(--shadow-card);
}

.strip-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px 16px;
  margin-bottom: 12px;
}

.strip-tools {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.archive-search {
  width: 220px;
}

.strip-head h2 {
  margin: 0 0 3px;
  color: var(--heading);
  font-family: var(--font-display);
  font-size: 15px;
  font-weight: 600;
  letter-spacing: -0.3px;
}

.strip-head p {
  margin: 0;
  color: var(--text-dim);
  font-size: 11px;
  line-height: 1.5;
}

.strip-count {
  flex: 0 0 auto;
  color: var(--text-dim);
  font-family: var(--mono);
  font-size: 10.5px;
}

.archive-cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(205px, 1fr));
  gap: 10px;
}

.archive-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.archive-table {
  border-radius: 8px;
}

.archive-table :deep(tr.archive-row-active > td.el-table__cell) {
  background-color: rgba(99, 91, 255, 0.07);
}

.archive-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  flex: 0 0 210px;
  padding: 12px 13px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel-2);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.2s ease, background 0.2s ease, box-shadow 0.2s ease,
    transform 0.2s ease;
}

.archive-card:hover {
  border-color: #cfd8e3;
  box-shadow: 0 4px 12px rgba(10, 37, 64, 0.06);
  transform: translateY(-1px);
}

.archive-card.active {
  border-color: rgba(99, 91, 255, 0.45);
  background: rgba(99, 91, 255, 0.08);
  box-shadow: 0 0 0 1px rgba(99, 91, 255, 0.16), 0 4px 12px rgba(99, 91, 255, 0.1);
}

.archive-card strong {
  overflow: hidden;
  color: var(--heading);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.archive-card span,
.archive-card small {
  overflow: hidden;
  color: var(--text-dim);
  font-size: 10px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.regression-layout {
  display: grid;
  grid-template-columns: 288px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.plan-list {
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: #fff;
  box-shadow: var(--shadow-card);
}

.list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 4px 5px 10px;
  border-bottom: 1px solid var(--border-soft);
}

.list-head strong {
  color: var(--heading);
  font-size: 12px;
}

.list-count {
  margin-left: 5px;
  color: var(--text-dim);
  font-family: var(--mono);
  font-size: 10px;
}

.plan-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  width: 100%;
  padding: 10px 9px;
  margin-top: 6px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.plan-item:hover {
  background: var(--panel-2);
}

.plan-item.active {
  border-color: rgba(99, 91, 255, 0.3);
  background: var(--accent-soft);
}

.plan-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.plan-line strong {
  overflow: hidden;
  color: var(--heading);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.plan-dot {
  flex: 0 0 7px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #c2c9d6;
}

.plan-dot.on {
  background: var(--ok);
}

.plan-item small {
  overflow: hidden;
  color: var(--text-dim);
  font-size: 10px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.plan-detail {
  min-width: 0;
  padding: 20px 22px;
  border: 1px solid var(--border);
  border-radius: 12px;
  background: #fff;
  box-shadow: var(--shadow-card);
}

.detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  padding-bottom: 12px;
  margin-bottom: 14px;
  border-bottom: 1px solid var(--border-soft);
}

.detail-head h2 {
  margin: 0 0 4px;
  color: var(--heading);
  font-family: var(--font-display);
  font-size: 16px;
  font-weight: 600;
  letter-spacing: -0.3px;
}

.detail-head p {
  margin: 0;
  color: var(--text-dim);
  font-size: 11.5px;
}

.full {
  width: 100%;
}

.mono-input :deep(.el-input__inner) {
  font-family: var(--mono);
  font-size: 12px;
}

.switch-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.field-hint {
  display: block;
  margin-top: 3px;
  color: var(--text-dim);
  font-size: 10px;
}

.plan-note {
  margin: 2px 0 12px;
  padding: 9px 10px;
  border: 1px solid #f0e2c9;
  border-radius: 7px;
  background: #fffaf0;
  color: #765317;
}

.plan-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--border-soft);
}

.history {
  margin-top: 16px;
}

.history-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}

.history-head h3 {
  margin: 0;
  color: var(--heading);
  font-family: var(--font-display);
  font-size: 14px;
  font-weight: 600;
}

.history-head span {
  color: var(--text-dim);
  font-size: 10.5px;
}

.text-danger {
  color: var(--err);
}

.run-summary {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 10px;
}

.run-summary div {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 8px 10px;
  border: 1px solid var(--border-soft);
  border-radius: 8px;
  background: var(--panel-2);
}

.run-summary span {
  color: var(--text-dim);
  font-size: 9.5px;
}

.run-summary strong {
  color: var(--heading);
  font-size: 11.5px;
}

.run-note {
  margin: 0 0 10px;
  color: var(--text-dim);
  font-size: 10.5px;
}

.workspace-change-alert {
  margin-bottom: 10px;
}

.run-notify {
  display: flex;
  gap: 8px;
  align-items: baseline;
  margin-top: 10px;
  padding: 8px 10px;
  border: 1px solid var(--border-soft);
  border-radius: 8px;
  font-size: 11px;
}

.run-notify strong {
  color: var(--heading);
  font-size: 10.5px;
}

.run-notify span {
  color: var(--text-dim);
}

.run-error {
  margin-top: 8px;
  color: var(--err);
  font-size: 11px;
}

@media (max-width: 1080px) {
  .regression-layout {
    grid-template-columns: 1fr;
  }

  .plan-list {
    display: block;
  }
}

@media (max-width: 640px) {
  .run-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
