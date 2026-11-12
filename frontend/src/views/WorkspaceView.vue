<template>
  <div class="workspace-shell">
    <header class="topbar">
      <div class="brand">
        <span class="brand-mark">DS</span>
        <div class="brand-text">
          <strong>{{ appName }}</strong>
          <small>SQL 数据加工 · 智能体协作</small>
        </div>
      </div>

      <div class="app-controls">
        <div class="control">
          <span class="control-label">应用</span>
          <el-select v-model="selection.appId" size="small" class="select-app">
            <el-option v-for="app in APPLICATIONS" :key="app.id" :label="app.id" :value="app.id" />
          </el-select>
        </div>

        <div class="control">
          <span class="control-label">场景</span>
          <el-select v-model="selection.scene" size="small" class="select-scene">
            <el-option label="开发自测" value="dev" />
            <el-option label="集成测试" value="integration" />
          </el-select>
        </div>

        <template v-if="selection.scene === 'dev'">
          <div class="control">
            <span class="control-label">GIT库名</span>
            <el-select v-model="selection.repoId" size="small" class="select-repo">
              <el-option v-for="repo in repos" :key="repo.id" :label="repo.id" :value="repo.id" />
            </el-select>
          </div>
          <div class="control">
            <span class="control-label">分支名</span>
            <el-select v-model="selection.branch" size="small" class="select-branch">
              <el-option v-for="branch in branches" :key="branch" :label="branch" :value="branch" />
            </el-select>
          </div>
        </template>

        <div v-else-if="selection.scene === 'integration'" class="control">
          <span class="control-label">环境名</span>
          <el-select v-model="selection.environment" size="small" class="select-env">
            <el-option v-for="env in environments" :key="env" :label="env" :value="env" />
          </el-select>
        </div>
      </div>

      <div class="topbar-center">
        <span class="pill" :class="{ live: store.connected }">
          <i class="dot"></i>{{ store.connected ? '实时连接' : '连接中…' }}
        </span>
        <span class="pill muted">{{ store.statusLabel }}</span>
      </div>
      <div class="topbar-right">
        <span class="user-chip">{{ store.me?.displayName || '未登录' }}</span>
        <router-link to="/admin" class="admin-link">管理后台</router-link>
      </div>
    </header>

    <div v-if="store.authError" class="auth-wall">
      <el-result icon="warning" title="需要专属访问链接" :sub-title="store.authError">
        <template #extra>
          <p class="hint">请向管理员获取形如 <code>/u/&lt;token&gt;</code> 的访问链接。</p>
        </template>
      </el-result>
    </div>

    <main v-else ref="rowRef" class="pane-row">
      <aside v-show="!leftCollapsed" class="pane pane-left" :style="{ width: leftWidth + 'px' }">
        <LeftPane />
      </aside>
      <div class="splitter" :class="{ collapsed: leftCollapsed }" @pointerdown="startDrag('left', $event)">
        <button
          type="button"
          class="splitter-toggle"
          :title="leftCollapsed ? '展开左栏' : '收起左栏'"
          @pointerdown.stop
          @click.stop="toggleLeft"
        >
          {{ leftCollapsed ? '›' : '‹' }}
        </button>
      </div>
      <section class="pane pane-center"><FlowPane /></section>
      <div class="splitter" :class="{ collapsed: rightCollapsed }" @pointerdown="startDrag('right', $event)">
        <button
          type="button"
          class="splitter-toggle"
          :title="rightCollapsed ? '展开右栏' : '收起右栏'"
          @pointerdown.stop
          @click.stop="toggleRight"
        >
          {{ rightCollapsed ? '‹' : '›' }}
        </button>
      </div>
      <section v-show="!rightCollapsed" class="pane pane-right" :style="{ width: rightWidth + 'px' }">
        <ChatPane />
      </section>
    </main>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { usePlatformStore } from '../stores/platform'
import { APPLICATIONS, APP_NAME } from '../config'
import LeftPane from '../components/LeftPane.vue'
import FlowPane from '../components/FlowPane.vue'
import ChatPane from '../components/ChatPane.vue'

const STORAGE_KEY = 'dsh.topbar.selection.v1'
const appName = APP_NAME
const store = usePlatformStore()

function initialSelection() {
  const app = APPLICATIONS[0]
  const repo = app.repos[0]
  const base = {
    appId: app.id,
    scene: 'dev',
    repoId: repo?.id || '',
    branch: repo?.branches[0] || '',
    environment: app.environments[0] || ''
  }
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null')
    if (!saved) return base
    const savedApp = APPLICATIONS.find((item) => item.id === saved.appId)
    if (!savedApp) return base
    const savedRepo = savedApp.repos.find((item) => item.id === saved.repoId) || savedApp.repos[0]
    return {
      appId: savedApp.id,
      scene: saved.scene === 'integration' ? 'integration' : 'dev',
      repoId: savedRepo?.id || '',
      branch: savedRepo?.branches.includes(saved.branch) ? saved.branch : savedRepo?.branches[0] || '',
      environment: savedApp.environments.includes(saved.environment)
        ? saved.environment
        : savedApp.environments[0] || ''
    }
  } catch (e) {
    return base
  }
}

const selection = reactive(initialSelection())

const currentApp = computed(() => APPLICATIONS.find((item) => item.id === selection.appId) || APPLICATIONS[0])
const repos = computed(() => currentApp.value?.repos || [])
const branches = computed(
  () => repos.value.find((repo) => repo.id === selection.repoId)?.branches || []
)
const environments = computed(() => currentApp.value?.environments || [])

watch(
  () => selection.appId,
  () => {
    const app = currentApp.value
    const repo = app.repos[0]
    selection.repoId = repo?.id || ''
    selection.branch = repo?.branches[0] || ''
    selection.environment = app.environments[0] || ''
  }
)

watch(
  () => selection.repoId,
  () => {
    const repo = repos.value.find((item) => item.id === selection.repoId)
    if (repo && !repo.branches.includes(selection.branch)) {
      selection.branch = repo.branches[0] || ''
    }
  }
)

watch(
  selection,
  (value) => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(value))
    } catch (e) {
      // storage may be unavailable
    }
  },
  { deep: true }
)

const PANE_SIZE_KEY = 'dsh.pane.sizes.v1'
const PANE_COLLAPSE_KEY = 'dsh.pane.collapsed.v1'
const MIN_PANE = 184
const MAX_PANE = 560
const MIN_CENTER = 320

const rowRef = ref(null)
const viewportWidth = typeof window !== 'undefined' ? window.innerWidth : 1440
const defaultPaneWidth = Math.min(420, Math.max(MIN_PANE, Math.round(viewportWidth * 0.25)))
const leftWidth = ref(defaultPaneWidth)
const rightWidth = ref(defaultPaneWidth)
const leftCollapsed = ref(false)
const rightCollapsed = ref(false)
let dragState = null

function readStored(key, fallback) {
  try {
    return JSON.parse(localStorage.getItem(key) || 'null') ?? fallback
  } catch (e) {
    return fallback
  }
}

function writeStored(key, value) {
  try {
    localStorage.setItem(key, JSON.stringify(value))
  } catch (e) {
    // storage may be unavailable
  }
}

function totalWidth() {
  return rowRef.value?.clientWidth || window.innerWidth
}

function splitterSpace() {
  return (leftCollapsed.value ? 16 : 5) + (rightCollapsed.value ? 16 : 5)
}

function maxWidthFor(side) {
  const other = side === 'left'
    ? (rightCollapsed.value ? 0 : rightWidth.value)
    : (leftCollapsed.value ? 0 : leftWidth.value)
  return Math.max(
    MIN_PANE,
    Math.min(MAX_PANE, totalWidth() - other - MIN_CENTER - splitterSpace())
  )
}

function clampWidth(value, side) {
  return Math.min(Math.max(Math.round(value), MIN_PANE), maxWidthFor(side))
}

function normalizeWidths() {
  if (!leftCollapsed.value) {
    leftWidth.value = clampWidth(leftWidth.value, 'left')
  }
  if (!rightCollapsed.value) {
    rightWidth.value = clampWidth(rightWidth.value, 'right')
  }

  if (!leftCollapsed.value && !rightCollapsed.value) {
    const available = totalWidth() - MIN_CENTER - splitterSpace()
    const sum = leftWidth.value + rightWidth.value
    if (available > 0 && sum > available) {
      const scale = available / sum
      leftWidth.value = Math.max(MIN_PANE, Math.floor(leftWidth.value * scale))
      rightWidth.value = Math.max(MIN_PANE, Math.floor(rightWidth.value * scale))
    }
  }
}

function initPanes() {
  const sizes = readStored(PANE_SIZE_KEY, null)
  const collapsed = readStored(PANE_COLLAPSE_KEY, null)
  const fallback = Math.round(totalWidth() * 0.25)

  leftWidth.value = sizes?.left ?? fallback
  rightWidth.value = sizes?.right ?? fallback
  leftCollapsed.value = !!collapsed?.left
  rightCollapsed.value = !!collapsed?.right
  normalizeWidths()
  window.addEventListener('resize', normalizeWidths)
}

function cleanupPanes() {
  window.removeEventListener('resize', normalizeWidths)
  window.removeEventListener('pointermove', onDragMove)
  window.removeEventListener('pointerup', endDrag)
  document.body.classList.remove('pane-resizing')
  dragState = null
}

function notifyPaneResize() {
  window.dispatchEvent(new CustomEvent('pane-resize'))
}

function startDrag(side, event) {
  if (event.button !== 0) return
  if ((side === 'left' && leftCollapsed.value) || (side === 'right' && rightCollapsed.value)) return
  event.preventDefault()
  dragState = {
    side,
    startX: event.clientX,
    startWidth: side === 'left' ? leftWidth.value : rightWidth.value
  }
  document.body.classList.add('pane-resizing')
  window.addEventListener('pointermove', onDragMove)
  window.addEventListener('pointerup', endDrag)
}

function onDragMove(event) {
  if (!dragState) return
  const delta = event.clientX - dragState.startX
  if (dragState.side === 'left') {
    leftWidth.value = clampWidth(dragState.startWidth + delta, 'left')
  } else {
    rightWidth.value = clampWidth(dragState.startWidth - delta, 'right')
  }
}

function endDrag() {
  if (!dragState) return
  dragState = null
  document.body.classList.remove('pane-resizing')
  window.removeEventListener('pointermove', onDragMove)
  window.removeEventListener('pointerup', endDrag)
  writeStored(PANE_SIZE_KEY, { left: leftWidth.value, right: rightWidth.value })
  notifyPaneResize()
}

function toggleLeft() {
  leftCollapsed.value = !leftCollapsed.value
  normalizeWidths()
  writeStored(PANE_SIZE_KEY, { left: leftWidth.value, right: rightWidth.value })
  writeStored(PANE_COLLAPSE_KEY, { left: leftCollapsed.value, right: rightCollapsed.value })
  notifyPaneResize()
}

function toggleRight() {
  rightCollapsed.value = !rightCollapsed.value
  normalizeWidths()
  writeStored(PANE_SIZE_KEY, { left: leftWidth.value, right: rightWidth.value })
  writeStored(PANE_COLLAPSE_KEY, { left: leftCollapsed.value, right: rightCollapsed.value })
  notifyPaneResize()
}

onMounted(() => {
  initPanes()
  store.bootstrap()
})
onUnmounted(() => {
  cleanupPanes()
  store.closeSocket()
})

watch(
  () => store.error,
  (message) => {
    if (message) {
      ElMessage.error(message)
      store.clearError()
    }
  }
)
</script>

<style scoped>
.app-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1 1 auto;
  min-width: 0;
  overflow-x: auto;
  overflow-y: hidden;
  scrollbar-width: thin;
}

.control {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 0 0 auto;
}

.control-label {
  color: var(--text-dim);
  font-size: 12px;
  white-space: nowrap;
}

.select-app {
  width: 108px;
}

.select-scene {
  width: 104px;
}

.select-repo {
  width: 136px;
}

.select-branch {
  width: 136px;
}

.select-env {
  width: 112px;
}

@media (max-width: 1400px) {
  .topbar-center {
    display: none;
  }
}

@media (max-width: 1100px) {
  .topbar {
    height: auto;
    flex: 0 0 auto;
    flex-wrap: wrap;
    padding: 8px 12px;
    row-gap: 8px;
  }

  .brand {
    flex: 1 1 auto;
  }

  .app-controls {
    order: 3;
    flex: 1 0 100%;
  }
}
</style>
