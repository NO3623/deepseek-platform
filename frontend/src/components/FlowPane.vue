<template>
  <div ref="paneRef" class="flow-pane">
    <div class="pane-header">
      <div class="flow-title">
        <h3>数据加工流转</h3>
        <el-popover
          v-model:visible="historyVisible"
          placement="bottom-start"
          :width="380"
          trigger="click"
        >
          <template #reference>
            <el-button link size="small" class="history-trigger">
              <el-icon><Clock /></el-icon>
              执行历史
              <span class="history-badge">{{ store.analysisRuns.length }}</span>
            </el-button>
          </template>

          <div class="execution-panel">
            <div class="execution-head">
              <strong>执行历史</strong>
              <span>{{ store.analysisRuns.length }} 条</span>
            </div>
            <div class="execution-list">
              <div v-if="!store.analysisRuns.length" class="execution-empty">
                还没有分析任务记录
              </div>
              <div
                v-for="run in store.analysisRuns"
                :key="run.id"
                class="execution-item"
                :class="{ active: store.historyRun?.id === run.id }"
                @click="selectHistoryRun(run)"
              >
                <div class="execution-time">{{ formatDateTime(run.startedAt) }}</div>
                <div class="execution-prompt" :title="run.prompt">{{ run.prompt || '分析任务' }}</div>
                <div class="execution-meta">
                  文件 {{ run.fileCount }} · 数据表 {{ run.tableCount }} · 作业 {{ run.jobCount }}
                </div>
              </div>
            </div>
          </div>
        </el-popover>
      </div>

      <div class="flow-actions">
        <span v-if="focusJobId" class="legend"><i class="legend-dot table"></i>数据表 {{ flow.tables }}</span>
        <span class="legend"><i class="legend-dot job"></i>SQL 作业 {{ flow.jobs }}</span>
        <el-button link size="small" @click="fitGraph">适应视图</el-button>
        <el-button link size="small" :disabled="!store.current || !!store.historyRun" @click="workflowVisible = true">
          测试工作流
        </el-button>
        <el-button link size="small" :loading="store.sqlLoading" :disabled="!!store.historyRun" @click="refresh">
          刷新
        </el-button>
      </div>
    </div>

    <div v-if="store.historyRun" class="history-bar">
      <span class="history-tag">历史执行</span>
      <span class="history-time">{{ formatDateTime(store.historyRun.startedAt) }}</span>
      <span class="history-prompt" :title="store.historyRun.prompt">{{ store.historyRun.prompt }}</span>
      <el-button link size="small" @click="store.exitHistory()">返回当前</el-button>
    </div>

    <div v-if="focusJobId" class="focus-bar">
      <span class="focus-tag">加工关系</span>
      <span class="focus-name" :title="focusJobLabel">{{ focusJobLabel }}</span>
      <el-button link size="small" @click="returnToJobs">返回作业视图</el-button>
    </div>

    <div class="flow-body">
      <div v-if="!store.current" class="flow-empty">
        <div class="empty-icon">▦</div>
        <p>选择或创建一个工作区</p>
        <p class="muted-text">工作区中的 SQL 作业会自动生成数据加工流转图</p>
      </div>

      <div v-else-if="!flow.files.length" class="flow-empty">
        <div class="empty-icon">SQL</div>
        <p>工作区里还没有可解析的 SQL 作业</p>
        <p class="muted-text">在左侧文件库中将 .sql 文件加入工作区，即可看到 SQL 作业的数据加工流转</p>
      </div>

      <VueFlow
        v-else
        :key="graphKey"
        :nodes="graph.nodes"
        :edges="graph.edges"
        :min-zoom="0.2"
        :max-zoom="1.6"
        fit-view-on-init
        :default-viewport="{ zoom: 0.9 }"
        class="flow-canvas"
        @pane-ready="onPaneReady"
      >
        <Background pattern-color="#e3e8ee" :gap="18" :size="1" />
        <Controls />
        <template #node-sql="nodeProps">
          <SqlFlowNode
            v-bind="nodeProps"
            @lineage="focusLineage(nodeProps.id)"
            @analysis="showAnalysis(nodeProps.id)"
          />
        </template>
      </VueFlow>
    </div>

    <div v-if="flow.warnings?.length" class="warning-strip">
      <span v-for="warning in flow.warnings" :key="warning">{{ warning }}</span>
    </div>

    <el-drawer
      v-model="analysisVisible"
      :title="analysisTitle"
      direction="rtl"
      size="440px"
      append-to-body
      class="analysis-drawer"
    >
      <div v-if="analysisData" class="analysis-content">
        <div class="analysis-file">{{ analysisData.relPath }}</div>
        <div class="analysis-chips">
          <span>{{ analysisData.statements }} 条语句</span>
          <span>{{ (analysisData.inputs || []).length }} 个输入</span>
          <span>{{ (analysisData.outputs || []).length }} 个产出</span>
        </div>

        <div class="analysis-section-title">分析步骤</div>
        <ol class="analysis-steps">
          <li v-for="(step, index) in analysisData.analysis || []" :key="index">{{ step }}</li>
        </ol>
        <p v-if="!(analysisData.analysis || []).length" class="muted-text">暂无分析过程</p>

        <div class="analysis-section-title">表关系</div>
        <div class="analysis-tables">
          <div>
            <span>输入表</span>
            <p>{{ (analysisData.inputs || []).join('、') || '无' }}</p>
          </div>
          <div>
            <span>产出表</span>
            <p>{{ (analysisData.outputs || []).join('、') || '无' }}</p>
          </div>
        </div>

        <p class="analysis-note">分析结论来自 SQL 静态解析，不代表 Agent 的实时推理。</p>
      </div>
    </el-drawer>

    <WorkflowPanel v-model="workflowVisible" />
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Clock } from '@element-plus/icons-vue'
import { MarkerType, VueFlow } from '@vue-flow/core'
import { Background } from '@vue-flow/background'
import { Controls } from '@vue-flow/controls'
import { usePlatformStore } from '../stores/platform'
import { formatDateTime } from '../format'
import SqlFlowNode from './SqlFlowNode.vue'
import WorkflowPanel from './WorkflowPanel.vue'

const store = usePlatformStore()
const paneRef = ref(null)
const fitTimers = new Set()
const historyVisible = ref(false)
const workflowVisible = ref(false)
let flowApi = null
let paneObserver = null
let resizeTimer = null

function onPaneReady(instance) {
  flowApi = instance
  scheduleFit()
}

function runFit() {
  const container = document.querySelector('.flow-canvas')
  const nodes = graph.value.nodes
  if (!container || !nodes.length) return

  const nodeWidth = 220
  const padding = 36
  let minX = Infinity
  let minY = Infinity
  let maxX = -Infinity
  let maxY = -Infinity

  for (const node of nodes) {
    const nodeHeight = node.data.kind === 'job' ? 108 : 64
    minX = Math.min(minX, node.position.x)
    minY = Math.min(minY, node.position.y)
    maxX = Math.max(maxX, node.position.x + nodeWidth)
    maxY = Math.max(maxY, node.position.y + nodeHeight)
  }

  const width = container.clientWidth
  const height = container.clientHeight
  if (!width || !height) return

  const contentWidth = Math.max(maxX - minX, 1)
  const contentHeight = Math.max(maxY - minY, 1)
  const zoom = Math.max(
    0.2,
    Math.min((width - padding * 2) / contentWidth, (height - padding * 2) / contentHeight, 1.1)
  )
  const x = (width - contentWidth * zoom) / 2 - minX * zoom
  const y = (height - contentHeight * zoom) / 2 - minY * zoom

  if (flowApi?.setViewport) {
    flowApi.setViewport({ x, y, zoom })
  }
}

function scheduleFit() {
  for (const timer of fitTimers) clearTimeout(timer)
  fitTimers.clear()
  nextTick(() => {
    runFit()
    fitTimers.add(setTimeout(runFit, 120))
    fitTimers.add(setTimeout(runFit, 420))
  })
}

function handlePaneResize() {
  if (resizeTimer) clearTimeout(resizeTimer)
  resizeTimer = setTimeout(scheduleFit, 80)
}

onMounted(() => {
  if (paneRef.value && typeof ResizeObserver !== 'undefined') {
    paneObserver = new ResizeObserver(handlePaneResize)
    paneObserver.observe(paneRef.value)
  }
  window.addEventListener('pane-resize', scheduleFit)
  scheduleFit()
})

onBeforeUnmount(() => {
  for (const timer of fitTimers) clearTimeout(timer)
  fitTimers.clear()
  if (resizeTimer) clearTimeout(resizeTimer)
  if (paneObserver) {
    paneObserver.disconnect()
    paneObserver = null
  }
  window.removeEventListener('pane-resize', scheduleFit)
})

const EMPTY = { nodes: [], edges: [], files: [], tables: 0, jobs: 0, warnings: [] }
const flow = computed(() => store.sqlFlow || EMPTY)

const focusJobId = ref(null)
const analysisVisible = ref(false)
const analysisData = ref(null)

const rawNodeById = computed(() => new Map(flow.value.nodes.map((node) => [node.id, node])))
const focusJobLabel = computed(() => rawNodeById.value.get(focusJobId.value)?.data?.label || '')
const analysisTitle = computed(() =>
  analysisData.value ? `${analysisData.value.label} · 思考过程` : '思考过程'
)

function edgeStyle() {
  return {
    type: 'smoothstep',
    markerEnd: { type: MarkerType.ArrowClosed, color: '#c9d4e3', width: 18, height: 18 },
    style: { stroke: '#c9d4e3', strokeWidth: 1.6 }
  }
}

/** Collapse table nodes into direct job-to-job dependencies. */
function jobEdges(raw) {
  const byId = rawNodeById.value
  const consumersByTable = new Map()
  const outputsByJob = new Map()

  for (const edge of raw.edges || []) {
    const source = byId.get(edge.source)
    const target = byId.get(edge.target)
    if (!source || !target) continue
    if (source.data.kind === 'job' && target.data.kind === 'table') {
      if (!outputsByJob.has(source.id)) outputsByJob.set(source.id, [])
      outputsByJob.get(source.id).push(target.id)
    } else if (source.data.kind === 'table' && target.data.kind === 'job') {
      if (!consumersByTable.has(source.id)) consumersByTable.set(source.id, [])
      consumersByTable.get(source.id).push(target.id)
    }
  }

  const edges = []
  const seen = new Set()
  for (const [producer, tables] of outputsByJob) {
    for (const table of tables) {
      for (const consumer of consumersByTable.get(table) || []) {
        if (consumer === producer) continue
        const id = `job-edge:${producer}->${consumer}`
        if (seen.has(id)) continue
        seen.add(id)
        edges.push({ id, source: producer, target: consumer, ...edgeStyle() })
      }
    }
  }
  return edges
}

const viewGraph = computed(() => {
  const raw = flow.value
  if (!raw.nodes.length) {
    return { nodes: [], edges: [] }
  }

  if (!focusJobId.value) {
    return {
      nodes: raw.nodes.filter((node) => node.data.kind === 'job'),
      edges: jobEdges(raw)
    }
  }

  const focus = rawNodeById.value.get(focusJobId.value)
  if (!focus) {
    return {
      nodes: raw.nodes.filter((node) => node.data.kind === 'job'),
      edges: jobEdges(raw)
    }
  }

  const related = new Set([focusJobId.value])
  for (const edge of raw.edges || []) {
    if (edge.source === focusJobId.value) related.add(edge.target)
    if (edge.target === focusJobId.value) related.add(edge.source)
  }
  return {
    nodes: raw.nodes.filter((node) => related.has(node.id)),
    edges: (raw.edges || []).filter(
      (edge) => related.has(edge.source) && related.has(edge.target)
    )
  }
})

const graphKey = computed(() => {
  const sessionId = store.current?.id || 'none'
  const historyId = store.historyRun?.id || 'live'
  const view = viewGraph.value
  const nodeIds = view.nodes.map((node) => node.id).join(',')
  const edgeIds = view.edges.map((edge) => edge.id).join(',')
  return `${sessionId}|${historyId}|${focusJobId.value || 'jobs'}|${nodeIds}|${edgeIds}`
})

watch(graphKey, scheduleFit)

watch(
  () => store.current?.id,
  () => {
    focusJobId.value = null
    analysisVisible.value = false
    analysisData.value = null
  }
)

watch(
  () => store.historyRun?.id,
  () => {
    focusJobId.value = null
    analysisVisible.value = false
    analysisData.value = null
    scheduleFit()
  }
)

async function selectHistoryRun(run) {
  historyVisible.value = false
  try {
    await store.selectAnalysisRun(run.id)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

const graph = computed(() => layout(viewGraph.value))

function focusLineage(jobId) {
  focusJobId.value = focusJobId.value === jobId ? null : jobId
}

function returnToJobs() {
  focusJobId.value = null
}

function showAnalysis(jobId) {
  const node = rawNodeById.value.get(jobId)
  if (!node) return
  analysisData.value = node.data
  analysisVisible.value = true
}

async function refresh() {
  await store.refreshWorkspace()
  await store.refreshSqlFlow()
}

function fitGraph() {
  runFit()
}

function layout(raw) {
  if (!raw || !raw.nodes.length) {
    return { nodes: [], edges: [] }
  }

  const nodes = raw.nodes.map((node) => ({
    ...node,
    position: { x: 0, y: 0 }
  }))
  const byId = new Map(nodes.map((node) => [node.id, node]))

  const edges = (raw.edges || [])
    .filter((edge) => byId.has(edge.source) && byId.has(edge.target))
    .map((edge) => ({
      ...edge,
      type: 'smoothstep',
      markerEnd: { type: MarkerType.ArrowClosed, color: '#c9d4e3', width: 18, height: 18 },
      style: { stroke: '#c9d4e3', strokeWidth: 1.6 }
    }))

  const adj = new Map(nodes.map((node) => [node.id, []]))
  const indegree = new Map(nodes.map((node) => [node.id, 0]))
  for (const edge of edges) {
    adj.get(edge.source).push(edge.target)
    indegree.set(edge.target, indegree.get(edge.target) + 1)
  }

  // Longest-path layering: input tables sit above, jobs in the middle, outputs below.
  const level = new Map(nodes.map((node) => [node.id, 0]))
  const queue = nodes.filter((node) => indegree.get(node.id) === 0).map((node) => node.id)
  let visited = 0
  while (queue.length) {
    const id = queue.shift()
    visited++
    for (const next of adj.get(id)) {
      level.set(next, Math.max(level.get(next), level.get(id) + 1))
      indegree.set(next, indegree.get(next) - 1)
      if (indegree.get(next) === 0) {
        queue.push(next)
      }
    }
  }
  if (visited < nodes.length) {
    // Cycles (UPDATE ... FROM the target itself) are rare; settle at a stable level.
    for (let pass = 0; pass < nodes.length; pass++) {
      for (const edge of edges) {
        level.set(edge.target, Math.min(Math.max(level.get(edge.target), level.get(edge.source) + 1), nodes.length))
      }
    }
  }

  const columns = new Map()
  for (const node of nodes) {
    const column = level.get(node.id) || 0
    if (!columns.has(column)) columns.set(column, [])
    columns.get(column).push(node)
  }

  const rowGap = 140
  const nodeGap = 236
  const widest = Math.max(...[...columns.values()].map((column) => column.length * nodeGap), 0)

  for (const [row, items] of [...columns.entries()].sort((a, b) => a[0] - b[0])) {
    const offset = (widest - items.length * nodeGap) / 2
    items.forEach((node, index) => {
      node.position = {
        x: 32 + offset + index * nodeGap,
        y: 32 + row * rowGap
      }
    })
  }

  return { nodes, edges }
}
</script>

<style scoped>
.flow-pane {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.flow-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.flow-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.history-trigger {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 0 !important;
  color: var(--text-dim);
  font-size: 12px;
}

.history-trigger:hover {
  color: var(--accent-strong);
}

.history-badge {
  min-width: 17px;
  padding: 0 5px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--panel-2);
  color: var(--text-dim);
  font-size: 10px;
  line-height: 15px;
  text-align: center;
}

.execution-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.execution-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  color: var(--text-dim);
  font-size: 11px;
}

.execution-head strong {
  color: var(--heading);
  font-size: 13px;
}

.execution-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 360px;
  overflow: auto;
}

.execution-empty {
  padding: 16px 8px;
  color: var(--text-dim);
  font-size: 12px;
  text-align: center;
}

.execution-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 9px;
  border: 1px solid transparent;
  border-radius: 8px;
  cursor: pointer;
}

.execution-item:hover {
  background: var(--panel-2);
}

.execution-item.active {
  border-color: rgba(99, 91, 255, 0.28);
  background: var(--accent-soft);
}

.execution-time {
  color: var(--accent-strong);
  font-family: var(--mono);
  font-size: 10.5px;
}

.execution-prompt {
  color: var(--text);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.execution-meta {
  color: var(--text-dim);
  font-size: 10.5px;
}

.history-bar {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid #f5e3c2;
  background: #fff8e8;
}

.history-tag {
  flex: 0 0 auto;
  padding: 2px 6px;
  border-radius: 4px;
  background: rgba(217, 138, 31, 0.14);
  color: #a16207;
  font-size: 10px;
}

.history-time {
  flex: 0 0 auto;
  color: #8a5200;
  font-family: var(--mono);
  font-size: 10.5px;
}

.history-prompt {
  flex: 1;
  min-width: 0;
  color: #6b4b12;
  font-size: 11.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.legend {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--text-dim);
  font-size: 11px;
  white-space: nowrap;
}

.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: 3px;
  display: inline-block;
}

.legend-dot.table {
  background: var(--accent);
}

.legend-dot.job {
  background: var(--warn);
}

.focus-bar {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--border-soft);
  background: #f6f9fc;
}

.focus-tag {
  flex: 0 0 auto;
  font-size: 10px;
  color: var(--accent-strong);
  background: var(--accent-soft);
  border-radius: 4px;
  padding: 2px 6px;
}

.focus-name {
  flex: 1;
  min-width: 0;
  color: var(--text);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.analysis-content {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.analysis-file {
  font-family: var(--mono);
  font-size: 12px;
  color: var(--accent-strong);
  word-break: break-all;
}

.analysis-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.analysis-chips span {
  font-size: 11px;
  color: var(--text-dim);
  background: var(--panel-2);
  border: 1px solid var(--border);
  border-radius: 999px;
  padding: 2px 8px;
}

.analysis-section-title {
  margin-top: 4px;
  font-size: 12px;
  font-weight: 600;
  color: var(--heading);
}

.analysis-steps {
  margin: 0;
  padding-left: 20px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.analysis-steps li {
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--text);
}

.analysis-tables {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.analysis-tables > div {
  background: var(--panel-2);
  border: 1px solid var(--border-soft);
  border-radius: 8px;
  padding: 8px 10px;
}

.analysis-tables span {
  font-size: 11px;
  color: var(--text-dim);
}

.analysis-tables p {
  margin: 4px 0 0;
  font-size: 12px;
  word-break: break-all;
}

.analysis-note {
  margin: 4px 0 0;
  font-size: 11px;
  color: var(--text-dim);
}

.muted-text {
  color: var(--text-dim);
  font-size: 12px;
}

.flow-body {
  flex: 1;
  min-height: 0;
  position: relative;
}

.flow-canvas {
  width: 100%;
  height: 100%;
}

.flow-empty {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--text-dim);
  text-align: center;
  padding: 24px;
}

.flow-empty p {
  margin: 0;
  font-size: 13px;
}

.empty-icon {
  width: 52px;
  height: 52px;
  border-radius: 14px;
  border: 1px dashed var(--border);
  background: var(--panel);
  color: var(--text-dim);
  display: flex;
  align-items: center;
  justify-content: center;
  font-family: var(--mono);
  font-size: 14px;
  margin-bottom: 6px;
}

.warning-strip {
  flex: 0 0 auto;
  display: flex;
  gap: 12px;
  overflow-x: auto;
  padding: 6px 12px;
  border-top: 1px solid #f5e3c2;
  color: #9a6700;
  font-size: 11px;
  background: #fff8e8;
}

@media (max-width: 1100px) {
  .flow-actions .legend {
    display: none;
  }
}
</style>
