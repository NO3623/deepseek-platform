<template>
  <el-drawer
    :model-value="modelValue"
    title="测试工作流"
    direction="rtl"
    size="min(760px, 92vw)"
    append-to-body
    class="workflow-drawer"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="workflow-panel">
      <section class="workflow-create">
        <div class="section-heading">
          <div>
            <strong>从 SQL 工作区创建</strong>
            <p>先生成测试要点，经确认后再准备断言草案。</p>
          </div>
          <el-button size="small" :loading="store.workflowLoading" @click="store.loadWorkflows()">
            刷新
          </el-button>
        </div>
        <el-form label-position="top" @submit.prevent="create">
          <el-form-item label="目标表">
            <el-select
              v-if="tableOptions.length"
              v-model="form.targetTable"
              filterable
              allow-create
              default-first-option
              clearable
              placeholder="选择或输入目标表"
            >
              <el-option v-for="table in tableOptions" :key="table" :label="table" :value="table" />
            </el-select>
            <el-input v-else v-model="form.targetTable" placeholder="例如 dws.sales_daily（可留空）" />
          </el-form-item>
          <el-form-item label="关注字段">
            <el-input v-model="form.targetFields" placeholder="逗号分隔，例如 gmv, uv" />
          </el-form-item>
          <el-form-item label="测试目标">
            <el-input
              v-model="form.description"
              type="textarea"
              :rows="2"
              resize="none"
              placeholder="描述业务口径、日期范围或希望验证的风险"
            />
          </el-form-item>
          <div class="create-footer">
            <span>仅生成草案，不执行 SQL</span>
            <el-button type="primary" :disabled="!store.current || !!store.historyRun" :loading="creating" @click="create">
              新建工作流
            </el-button>
          </div>
        </el-form>
      </section>

      <div class="workflow-layout">
        <aside class="workflow-list">
          <div class="list-heading">本会话工作流 <span>{{ store.workflows.length }}</span></div>
          <button
            v-for="workflow in store.workflows"
            :key="workflow.id"
            type="button"
            class="workflow-list-item"
            :class="{ active: workflow.id === selectedId }"
            @click="openWorkflow(workflow.id)"
          >
            <span class="status-mark" :class="`status-${workflow.status.toLowerCase()}`"></span>
            <span class="workflow-list-copy">
              <strong>{{ workflow.targetTable || 'SQL 工作区分析' }}</strong>
              <small>{{ statusLabel(workflow.status) }} · {{ formatDate(workflow.updatedAt) }}</small>
            </span>
          </button>
          <div v-if="!store.workflows.length" class="list-empty">创建后，阶段记录会显示在这里。</div>
        </aside>

        <main v-if="detail" class="workflow-detail">
          <div class="detail-heading">
            <div>
              <h3>{{ detail.workflow.targetTable || 'SQL 工作区分析' }}</h3>
              <p>{{ detail.workflow.description || '未填写测试目标' }}</p>
            </div>
            <div class="detail-meta">
              <el-tag v-if="archiveCount" size="small" effect="plain" type="success">
                已归档 {{ archiveCount }}
              </el-tag>
              <el-button size="small" :disabled="!canArchive" @click="openArchiveDialog">归档</el-button>
              <span class="state-pill" :class="`status-${detail.workflow.status.toLowerCase()}`">
                {{ statusLabel(detail.workflow.status) }}
              </span>
            </div>
          </div>

          <div class="stage-track">
              <div
                v-for="stage in stages"
                :key="stage.id"
                class="stage-row"
                :class="{ selected: selectedArtifactStage === stage.id }"
                @click="selectedArtifactStage = stage.id"
              >
              <div class="stage-index" :class="{ complete: stage.approved }">{{ stage.index }}</div>
              <div class="stage-copy">
                <strong>{{ stage.name }}</strong>
                <small>{{ stage.description }}</small>
                <div v-if="stage.latestRun" class="stage-meta">
                  第 {{ stage.latestRun.attempt }} 次 · {{ stageStatusLabel(stage.latestRun.status) }}
                  <span v-if="stage.latestRun.errorMessage" class="stage-error">{{ stage.latestRun.errorMessage }}</span>
                </div>
                <div v-if="stage.artifact" class="artifact-meta">
                  产物 v{{ stage.artifact.version }} · {{ reviewLabel(stage.artifact.reviewStatus) }}
                </div>
              </div>
              <el-button
                v-if="stage.id === 'TEST_POINTS'"
                size="small"
                :disabled="!canRunPoints"
                :loading="runningStage === stage.id"
                @click.stop="runStage(stage.id)"
              >
                {{ stage.latestRun?.status === 'FAILED' ? '重试' : '生成要点' }}
              </el-button>
              <el-button
                v-else
                size="small"
                :disabled="!canRunAssertions"
                :loading="runningStage === stage.id"
                @click.stop="runStage(stage.id)"
              >
                {{ stage.latestRun?.status === 'FAILED' ? '重试' : '准备断言' }}
              </el-button>
            </div>
          </div>

          <section v-if="activeArtifact" class="artifact-editor">
            <div class="artifact-heading">
              <div>
                <strong>{{ activeArtifact.stage === 'TEST_POINTS' ? '测试要点草案' : '断言草案' }}</strong>
                <small>v{{ activeArtifact.version }} · {{ activeArtifact.createdBy === 'USER' ? '用户修订' : 'Agent 生成' }}</small>
              </div>
              <el-tag size="small" effect="plain" :type="reviewTagType(activeArtifact.reviewStatus)">
                {{ reviewLabel(activeArtifact.reviewStatus) }}
              </el-tag>
            </div>
            <el-input
              v-model="editorText"
              type="textarea"
              :rows="12"
              resize="vertical"
              class="artifact-json"
              :disabled="activeArtifact.reviewStatus === 'APPROVED' || activeArtifact.reviewStatus === 'SUPERSEDED'"
            />
            <div class="artifact-actions">
              <span class="hash" :title="activeArtifact.contentHash">SHA-256 {{ activeArtifact.contentHash.slice(0, 12) }}…</span>
              <template v-if="activeArtifact.reviewStatus === 'PENDING' || activeArtifact.reviewStatus === 'REJECTED'">
                <el-button size="small" @click="saveRevision">保存修订</el-button>
                <el-button size="small" type="danger" plain @click="decide(activeArtifact.id, 'reject')">驳回</el-button>
                <el-button size="small" type="primary" :disabled="!canApproveArtifact" @click="decide(activeArtifact.id, 'approve')">
                  确认产物
                </el-button>
              </template>
              <span v-else-if="activeArtifact.reviewStatus === 'APPROVED'" class="approved-note">已确认，可进入下一阶段</span>
            </div>
            <p
              v-if="activeArtifact.stage === 'TEST_POINTS'
                && ['PENDING', 'REJECTED'].includes(activeArtifact.reviewStatus)
                && !canApproveArtifact"
              class="approval-hint"
            >
              确认前请修订业务假设和待确认问题，并将其 status 设为 CONFIRMED。
            </p>
            <p v-if="canArchive" class="archive-hint">
              测试要点和断言均已确认；断言通过只读安全检查后即可归档。
            </p>
          </section>

          <div class="execution-note">
            <span class="note-mark">i</span>
            当前版本只生成测试要点和断言草案；不会执行 SQL，也不会连接数据库。
          </div>
        </main>
        <main v-else class="workflow-detail empty-detail">
          <div class="empty-mark">↗</div>
          <strong>选择一个工作流</strong>
          <p>工作流会保存阶段输入、产物版本和人工确认。</p>
        </main>
      </div>

      <el-dialog
        v-model="archiveVisible"
        title="归档为回归基线"
        width="min(460px, 92vw)"
        append-to-body
      >
        <el-form label-position="top">
          <el-form-item label="归档名称">
            <el-input v-model="archiveForm.name" maxlength="120" placeholder="例如 dws_sales_daily-20261123" />
          </el-form-item>
          <el-form-item label="说明（可选）">
            <el-input
              v-model="archiveForm.description"
              type="textarea"
              :rows="3"
              resize="none"
              maxlength="2000"
              placeholder="记录本次基线的范围或目的"
            />
          </el-form-item>
        </el-form>
        <p class="archive-note">
          归档会固定已确认的测试要点、断言，以及工作区中的 SQL/CSV/TSV/JSON/JSONL/TXT 文件内容和哈希（总量最多 10 MiB）。之后修改这些文件不会改变既有归档；首版只做只读安全检查，不连接数据库。
        </p>
        <template #footer>
          <el-button @click="archiveVisible = false">取消</el-button>
          <el-button type="primary" :loading="archiving" @click="submitArchive">创建归档</el-button>
        </template>
      </el-dialog>
    </div>
  </el-drawer>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { usePlatformStore } from '../stores/platform'

const props = defineProps({ modelValue: { type: Boolean, default: false } })
const emit = defineEmits(['update:modelValue'])
const store = usePlatformStore()
const form = reactive({ targetTable: '', targetFields: '', description: '' })
const selectedId = ref('')
const selectedArtifactStage = ref('TEST_POINTS')
const creating = ref(false)
const runningStage = ref('')
const editorText = ref('')
const archives = ref([])
const archiveTotal = ref(0)
const archiveVisible = ref(false)
const archiving = ref(false)
const archiveForm = reactive({ name: '', description: '' })
let pollTimer = null

const detail = computed(() => store.workflowDetail)
const tableOptions = computed(() => [...new Set(
  (store.sqlFlow.nodes || [])
    .filter((node) => node.data?.kind === 'table')
    .map((node) => node.data?.label)
    .filter(Boolean)
)])

function latestArtifact(stage) {
  return [...(detail.value?.artifacts || [])]
    .filter((artifact) => artifact.stage === stage)
    .sort((a, b) => b.version - a.version)[0] || null
}

function latestRun(stage) {
  return [...(detail.value?.stageRuns || [])]
    .filter((run) => run.stage === stage)
    .sort((a, b) => b.attempt - a.attempt)[0] || null
}

const pointsArtifact = computed(() => latestArtifact('TEST_POINTS'))
const assertionsArtifact = computed(() => latestArtifact('ASSERTIONS'))
const activeArtifact = computed(() => {
  return selectedArtifactStage.value === 'ASSERTIONS'
    ? assertionsArtifact.value
    : pointsArtifact.value
})
const canApproveArtifact = computed(() => {
  if (activeArtifact.value?.reviewStatus !== 'PENDING') return false
  if (activeArtifact.value.stage !== 'TEST_POINTS') return true
  try {
    const content = JSON.parse(editorText.value)
    return ['assumptions', 'unresolvedQuestions'].every((field) =>
      Array.isArray(content[field]) && content[field].every((item) => item.status === 'CONFIRMED')
    )
  } catch {
    return false
  }
})
const canRunPoints = computed(() =>
  detail.value && !['RUNNING', 'WAITING_REVIEW', 'CANCELLED'].includes(detail.value.workflow.status)
)
const canRunAssertions = computed(() =>
  canRunPoints.value
  && pointsArtifact.value?.reviewStatus === 'APPROVED'
  && assertionsArtifact.value?.reviewStatus !== 'PENDING'
)
const canArchive = computed(() => Boolean(
  detail.value?.workflow
  && pointsArtifact.value?.reviewStatus === 'APPROVED'
  && assertionsArtifact.value?.reviewStatus === 'APPROVED'
))
const archiveCount = computed(() => archiveTotal.value)

const stages = computed(() => [
  {
    id: 'TEST_POINTS',
    index: '01',
    name: '要点设计',
    description: '从 SQL 与测试目标整理边界、风险和待确认假设。',
    artifact: pointsArtifact.value,
    latestRun: latestRun('TEST_POINTS'),
    approved: pointsArtifact.value?.reviewStatus === 'APPROVED'
  },
  {
    id: 'ASSERTIONS',
    index: '02',
    name: '断言准备',
    description: '将已确认的测试要点映射为断言 SQL 草案。',
    artifact: assertionsArtifact.value,
    latestRun: latestRun('ASSERTIONS'),
    approved: assertionsArtifact.value?.reviewStatus === 'APPROVED'
  }
])

watch(() => activeArtifact.value?.id, () => {
  editorText.value = activeArtifact.value ? JSON.stringify(activeArtifact.value.content, null, 2) : ''
}, { immediate: true })

watch(() => detail.value?.workflow?.id, (id) => {
  selectedId.value = id || ''
  loadArchives()
}, { immediate: true })

watch(() => props.modelValue, (open) => {
  if (open) {
    store.loadWorkflows().catch(showError)
    pollTimer = setInterval(() => {
      if (props.modelValue && detail.value?.workflow.status === 'RUNNING') {
        store.loadWorkflows().catch(() => {})
      }
    }, 1800)
  } else if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
})

onMounted(() => {
  if (props.modelValue) store.loadWorkflows().catch(showError)
})

onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
})

async function create() {
  if (creating.value || !store.current) return
  creating.value = true
  try {
    const targetFields = form.targetFields.split(',').map((field) => field.trim()).filter(Boolean)
    const workflow = await store.createWorkflow({
      targetTable: form.targetTable.trim() || null,
      targetFields,
      sqlDialect: 'hive',
      description: form.description.trim()
    })
    selectedId.value = workflow.id
    selectedArtifactStage.value = 'TEST_POINTS'
    form.description = ''
    ElMessage.success('工作流已创建')
  } catch (e) {
    showError(e)
  } finally {
    creating.value = false
  }
}

async function openWorkflow(id) {
  try {
    selectedId.value = id
    selectedArtifactStage.value = 'TEST_POINTS'
    await store.selectWorkflow(id)
  } catch (e) {
    showError(e)
  }
}

async function runStage(stage) {
  selectedArtifactStage.value = stage
  runningStage.value = stage
  try {
    await store.runWorkflowStage(stage)
    ElMessage.success('阶段任务已提交')
  } catch (e) {
    showError(e)
  } finally {
    runningStage.value = ''
  }
}

async function decide(artifactId, decision) {
  let rationale = ''
  if (decision === 'reject') {
    try {
      const result = await ElMessageBox.prompt('可选：说明需要修改的原因', '驳回产物', {
        inputPlaceholder: '填写建议，帮助后续修订',
        inputValidator: () => true,
        confirmButtonText: '驳回',
        cancelButtonText: '取消'
      })
      rationale = result.value || ''
    } catch {
      return
    }
  }
  try {
    await store.decideWorkflowArtifact(artifactId, decision, rationale)
    ElMessage.success(decision === 'approve' ? '产物已确认' : '产物已驳回')
  } catch (e) {
    showError(e)
  }
}

async function saveRevision() {
  try {
    const content = JSON.parse(editorText.value)
    const result = await ElMessageBox.prompt('说明本次修订内容（可选）', '保存新版本', {
      inputPlaceholder: '例如：补充订单重复关联场景',
      inputValidator: () => true,
      confirmButtonText: '保存修订',
      cancelButtonText: '取消'
    })
    await store.reviseWorkflowArtifact(activeArtifact.value.id, content, result.value || '')
    ElMessage.success('已保存为新的待确认版本')
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') showError(e)
  }
}

async function loadArchives() {
  const workflowId = detail.value?.workflow?.id
  if (!workflowId) {
    archives.value = []
    archiveTotal.value = 0
    return
  }
  try {
    const page = await api.archives({ workflowId, size: 100 })
    archives.value = page.items
    archiveTotal.value = page.total
  } catch (e) {
    archives.value = []
    archiveTotal.value = 0
  }
}

function openArchiveDialog() {
  const workflow = detail.value?.workflow
  if (!workflow) return
  const now = new Date()
  const stamp = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}`
  archiveForm.name = `${workflow.targetTable || 'SQL 基线'}-${stamp}`
  archiveForm.description = workflow.description || ''
  archiveVisible.value = true
}

async function submitArchive() {
  const workflow = detail.value?.workflow
  if (!workflow || archiving.value) return
  if (!archiveForm.name.trim()) {
    ElMessage.warning('请填写归档名称')
    return
  }
    archiving.value = true
  try {
    await api.createArchive({
      workflowId: workflow.id,
      name: archiveForm.name.trim(),
      description: archiveForm.description.trim()
    })
    archiveVisible.value = false
    await loadArchives()
    ElMessage.success('已归档，可在回归测试中引用')
  } catch (e) {
    showError(e)
  } finally {
    archiving.value = false
  }
}

function statusLabel(status) {
  return ({
    DRAFT: '待开始',
    RUNNING: '运行中',
    WAITING_REVIEW: '待确认',
    NEEDS_REVISION: '需修订',
    READY: '可继续',
    FAILED: '阶段失败',
    CANCELLED: '已取消'
  })[status] || status
}

function stageStatusLabel(status) {
  return ({
    QUEUED: '排队中',
    RUNNING: '运行中',
    SUCCEEDED: '已生成',
    FAILED: '失败',
    CANCELLED: '已取消'
  })[status] || status
}

function reviewLabel(status) {
  return ({
    PENDING: '待确认',
    APPROVED: '已确认',
    REJECTED: '已驳回',
    SUPERSEDED: '旧版本'
  })[status] || status
}

function reviewTagType(status) {
  return status === 'APPROVED' ? 'success' : status === 'REJECTED' ? 'danger' : 'warning'
}

function formatDate(value) {
  if (!value) return ''
  return new Date(value).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

function showError(error) {
  ElMessage.error(error?.message || '工作流操作失败')
}
</script>

<style scoped>
.workflow-panel { display: flex; flex-direction: column; gap: 14px; height: 100%; color: var(--text); }
.workflow-create { padding: 16px 18px 12px; border: 1px solid var(--border); border-radius: 10px; background: #fff; }
.section-heading, .detail-heading, .artifact-heading, .create-footer, .artifact-actions { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.section-heading strong, .artifact-heading strong { color: var(--heading); font-size: 13px; }
.section-heading p, .detail-heading p { margin: 4px 0 0; color: var(--text-dim); font-size: 11px; }
.workflow-create :deep(.el-form-item) { margin: 10px 0 0; }
.workflow-create :deep(.el-form-item__label) { height: auto; margin-bottom: 3px; color: var(--text-dim); font-size: 11px; line-height: 1.4; }
.workflow-create :deep(.el-select), .workflow-create :deep(.el-input) { width: 100%; }
.create-footer { margin-top: 8px; color: var(--text-dim); font-size: 10.5px; }
.workflow-layout { display: grid; grid-template-columns: 205px minmax(0, 1fr); gap: 14px; flex: 1; min-height: 0; }
.workflow-list { min-height: 0; overflow: auto; padding-right: 8px; border-right: 1px solid var(--border-soft); }
.list-heading { display: flex; align-items: center; gap: 7px; margin: 4px 0 9px; color: var(--heading); font-size: 11px; font-weight: 600; }
.list-heading span { color: var(--text-dim); font-family: var(--mono); font-weight: 400; }
.workflow-list-item { display: flex; align-items: flex-start; gap: 8px; width: 100%; padding: 9px 8px; border: 0; border-radius: 7px; background: transparent; text-align: left; cursor: pointer; }
.workflow-list-item:hover { background: var(--panel-2); }
.workflow-list-item.active { background: var(--accent-soft); }
.status-mark { flex: 0 0 7px; width: 7px; height: 7px; margin-top: 4px; border-radius: 50%; background: #b6bfce; }
.status-running { color: var(--accent-strong); }
.status-mark.status-running { background: var(--accent); }
.status-waiting_review, .status-needs_revision { color: #a16207; }
.status-mark.status-waiting_review, .status-mark.status-needs_revision { background: var(--warn); }
.status-ready, .status-draft { color: var(--text-dim); }
.status-mark.status-ready { background: var(--ok); }
.status-failed, .status-cancelled { color: var(--err); }
.status-mark.status-failed, .status-mark.status-cancelled { background: var(--err); }
.workflow-list-copy { display: flex; flex-direction: column; min-width: 0; gap: 3px; }
.workflow-list-copy strong { overflow: hidden; color: var(--heading); font-size: 11.5px; text-overflow: ellipsis; white-space: nowrap; }
.workflow-list-copy small, .list-empty { color: var(--text-dim); font-size: 10px; }
.list-empty { padding: 12px 6px; line-height: 1.5; }
.workflow-detail { min-width: 0; min-height: 0; overflow: auto; padding: 2px 3px 8px; }
.detail-heading { align-items: flex-start; padding-bottom: 12px; border-bottom: 1px solid var(--border-soft); }
.detail-meta { display: flex; align-items: center; justify-content: flex-end; flex-wrap: wrap; gap: 7px; flex: 0 0 auto; }
.detail-heading h3 { margin: 0; color: var(--heading); font-family: var(--font-display); font-size: 16px; font-weight: 600; letter-spacing: -0.3px; }
.detail-heading p { max-width: 480px; line-height: 1.5; }
.state-pill { flex: 0 0 auto; padding: 3px 8px; border: 1px solid var(--border); border-radius: 999px; background: var(--panel-2); font-size: 10px; }
.stage-track { display: flex; flex-direction: column; gap: 0; padding: 8px 0; }
.stage-row { display: grid; grid-template-columns: 28px minmax(0, 1fr) auto; align-items: center; gap: 10px; padding: 12px 2px; border-bottom: 1px solid var(--border-soft); cursor: pointer; }
.stage-row:hover, .stage-row.selected { background: var(--panel-2); }
.stage-index { display: grid; width: 26px; height: 26px; place-items: center; border: 1px solid var(--border); border-radius: 50%; color: var(--text-dim); font-family: var(--mono); font-size: 10px; }
.stage-index.complete { border-color: rgba(47, 158, 104, .32); background: rgba(47, 158, 104, .08); color: var(--ok); }
.stage-copy { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.stage-copy strong { color: var(--heading); font-size: 12px; }
.stage-copy small, .stage-meta, .artifact-meta { color: var(--text-dim); font-size: 10px; line-height: 1.45; }
.stage-error { display: block; color: var(--err); }
.artifact-editor { margin-top: 8px; padding: 14px; border: 1px solid var(--border); border-radius: 10px; background: #fff; }
.artifact-heading { margin-bottom: 9px; }
.artifact-heading > div { display: flex; flex-direction: column; gap: 3px; }
.artifact-heading small { color: var(--text-dim); font-size: 10px; }
.artifact-json :deep(.el-textarea__inner) { font-family: var(--mono); font-size: 11px; line-height: 1.55; }
.artifact-actions { flex-wrap: wrap; margin-top: 9px; }
.hash { margin-right: auto; color: var(--text-dim); font-family: var(--mono); font-size: 9px; }
.approved-note { color: var(--ok); font-size: 10px; }
.approval-hint { margin: 8px 0 0; color: #a16207; font-size: 10px; line-height: 1.45; }
.archive-hint { margin: 8px 0 0; color: var(--ok); font-size: 10px; line-height: 1.45; }
.archive-note { margin: 4px 0 0; color: var(--text-dim); font-size: 10.5px; line-height: 1.55; }
.execution-note { display: flex; align-items: flex-start; gap: 7px; margin-top: 10px; padding: 9px 10px; border: 1px solid #f0e2c9; border-radius: 7px; background: #fffaf0; color: #765317; font-size: 10px; line-height: 1.5; }
.note-mark { display: grid; flex: 0 0 15px; width: 15px; height: 15px; place-items: center; border-radius: 50%; background: rgba(217, 138, 31, .14); font-weight: 700; }
.empty-detail { display: flex; flex-direction: column; align-items: center; justify-content: center; color: var(--text-dim); text-align: center; }
.empty-detail strong { color: var(--heading); font-size: 13px; }
.empty-detail p { font-size: 11px; }
.empty-mark { display: grid; width: 36px; height: 36px; margin-bottom: 9px; place-items: center; border: 1px dashed var(--border); border-radius: 10px; color: var(--accent); font-size: 20px; }
@media (max-width: 680px) {
  .workflow-layout { grid-template-columns: 1fr; }
  .workflow-list { max-height: 130px; padding: 0 0 8px; border-right: 0; border-bottom: 1px solid var(--border-soft); }
  .workflow-list-item { display: inline-flex; width: min(230px, 90%); vertical-align: top; }
  .stage-row { grid-template-columns: 26px minmax(0, 1fr); }
  .stage-row > .el-button { grid-column: 2; justify-self: start; }
}
</style>
