<template>
  <div class="left-pane">
    <el-tabs v-model="tab" class="left-tabs">
      <el-tab-pane label="文件" name="files">
        <div class="pane-tools">
          <el-input
            v-model="keyword"
            size="small"
            placeholder="搜索文件"
            clearable
            @keyup.enter="search"
            @clear="search"
          />
        </div>

        <div class="list-scroll">
          <div v-if="!store.files.length" class="empty-tip">文件库为空</div>
          <div
            v-for="file in store.files"
            :key="file.id"
            class="file-row"
            :class="{ selected: selected.includes(file.id) }"
            @click="toggle(file.id)"
          >
            <el-checkbox
              :model-value="selected.includes(file.id)"
              :disabled="!!store.historyRun"
              @click.stop
              @change="toggle(file.id)"
            />
            <div class="file-main">
              <span class="file-name" :title="file.name">{{ file.name }}</span>
              <span class="file-meta">{{ formatSize(file.size) }} · {{ formatTime(file.createdAt) }}</span>
            </div>
            <el-button link size="small" @click.stop="view(file)">查看</el-button>
          </div>
        </div>

        <div class="pane-footer">
          <span class="muted-text">已选 {{ selected.length }} 个</span>
          <el-button size="small" type="primary" :disabled="!selected.length || !store.current || !!store.historyRun" @click="addToWorkspace">
            加入工作区
          </el-button>
        </div>
      </el-tab-pane>

      <el-tab-pane label="工作区" name="workspace">
        <div class="pane-tools">
          <span class="muted-text">
            {{ store.historyRun ? '历史执行快照' : store.current ? store.current.title : '未选择会话' }}
          </span>
          <el-button v-if="!store.historyRun" size="small" link @click="store.refreshWorkspace()">
            刷新
          </el-button>
        </div>
        <div v-if="store.historyRun" class="history-hint">
          <span class="history-time">{{ formatDateTime(store.historyRun.startedAt) }}</span>
          <span class="history-prompt" :title="store.historyRun.prompt">{{ store.historyRun.prompt }}</span>
          <el-button link size="small" @click="store.exitHistory()">返回当前</el-button>
        </div>
        <div class="list-scroll">
          <div v-if="!store.workspace.length" class="empty-tip">
            {{ store.historyRun ? '该次执行的工作区为空' : '工作区为空，从文件库加入文件' }}
          </div>
          <div v-for="entry in store.workspace" :key="entry.relPath" class="file-row">
            <span class="tag" :class="entry.attached ? 'tag-blue' : 'tag-green'">
              {{ entry.attached ? '输入' : '产出' }}
            </span>
            <div class="file-main">
              <span class="file-name" :title="entry.relPath">{{ entry.name }}</span>
              <span class="file-meta">{{ formatSize(entry.size) }} · {{ formatTime(entry.modifiedAt) }}</span>
            </div>
            <el-button
              v-if="entry.attached && entry.fileId"
              link
              size="small"
              @click="download(entry.fileId)"
            >
              下载
            </el-button>
            <el-button
              v-if="entry.attached && entry.fileId && !store.historyRun"
              link
              size="small"
              @click="removeWorkspace(entry.fileId)"
            >
              移除
            </el-button>
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>

    <FileViewer v-model="viewerVisible" :file="viewingFile" />
  </div>
</template>

<script setup>
import { onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { usePlatformStore } from '../stores/platform'
import { api } from '../api'
import { formatDateTime } from '../format'
import FileViewer from './FileViewer.vue'

const store = usePlatformStore()
const tab = ref('files')
const keyword = ref('')
const selected = ref([])
const viewerVisible = ref(false)
const viewingFile = ref(null)

onMounted(() => {
  if (!store.files.length) store.loadFiles()
})

function search() {
  store.fileKeyword = keyword.value
  store.loadFiles()
}

function toggle(id) {
  if (store.historyRun) return
  const index = selected.value.indexOf(id)
  if (index >= 0) {
    selected.value.splice(index, 1)
  } else {
    selected.value.push(id)
  }
}

watch(
  () => store.historyRun?.id,
  (id) => {
    if (id) {
      tab.value = 'workspace'
      selected.value = []
    }
  }
)

function view(file) {
  viewingFile.value = file
  viewerVisible.value = true
}

async function addToWorkspace() {
  if (store.historyRun) return
  if (!store.current) {
    ElMessage.warning('请先创建或选择一个会话')
    return
  }
  await store.addFiles(selected.value)
  selected.value = []
  ElMessage.success('已加入工作区')
  tab.value = 'workspace'
}

async function removeWorkspace(fileId) {
  if (store.historyRun) return
  await store.removeWorkspaceFile(fileId)
}

function download(fileId) {
  window.open(api.fileContentUrl(fileId), '_blank')
}

function formatSize(size) {
  if (!size && size !== 0) return '-'
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}

function formatTime(value) {
  if (!value) return ''
  const date = new Date(value)
  const now = new Date()
  const sameDay = date.toDateString() === now.toDateString()
  return sameDay
    ? date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
    : date.toLocaleDateString('zh-CN', { month: '2-digit', day: '2-digit' })
}
</script>

<style scoped>
.left-pane {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--panel);
}

.left-tabs {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.left-tabs :deep(.el-tabs__header) {
  padding: 0 12px;
  background: var(--panel);
  flex: 0 0 auto;
}

.left-tabs :deep(.el-tabs__item) {
  padding: 0 10px;
  font-size: 13px;
}

.left-tabs :deep(.el-tabs__content) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.left-tabs :deep(.el-tab-pane) {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

.pane-tools {
  display: flex;
  gap: 8px;
  align-items: center;
  padding: 10px 12px;
  flex: 0 0 auto;
}

.pane-tools .el-input {
  flex: 1;
}

.list-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 0 8px 8px;
}

.file-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px;
  border-radius: 8px;
  cursor: pointer;
  border: 1px solid transparent;
}

.file-row:hover {
  background: var(--panel-2);
}

.file-row.selected {
  background: var(--accent-soft);
  border-color: rgba(77, 107, 254, 0.35);
}

.file-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.file-name {
  font-size: 13px;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.file-meta {
  font-size: 11px;
  color: var(--text-dim);
}

.empty-tip {
  color: var(--text-dim);
  font-size: 12px;
  text-align: center;
  padding: 24px 12px;
}

.pane-footer {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border-top: 1px solid var(--border-soft);
}

.muted-text {
  color: var(--text-dim);
  font-size: 12px;
}

.history-hint {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 8px 8px;
  padding: 7px 8px;
  border: 1px solid #f5e3c2;
  border-radius: 8px;
  background: #fff8e8;
}

.history-hint .history-time {
  flex: 0 0 auto;
  color: #8a5200;
  font-family: var(--mono);
  font-size: 10px;
}

.history-hint .history-prompt {
  flex: 1;
  min-width: 0;
  color: #6b4b12;
  font-size: 11px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tag {
  font-size: 10px;
  padding: 2px 6px;
  border-radius: 4px;
  flex: 0 0 auto;
}

.tag-blue {
  background: rgba(77, 107, 254, 0.12);
  color: var(--accent-strong);
}

.tag-green {
  background: rgba(47, 158, 104, 0.12);
  color: #2f7d57;
}
</style>
