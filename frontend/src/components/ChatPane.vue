<template>
  <div class="chat-pane">
    <header class="chat-topbar">
      <div class="chat-heading">
        <span class="chat-status" :class="{ running: store.running }" :title="store.statusLabel"></span>
        <h3 :title="store.current?.title || '对话'">{{ store.current?.title || '对话' }}</h3>
        <span v-if="store.current" class="model-tag">{{ store.current.model }}</span>
      </div>

      <div class="chat-actions">
        <el-button
          v-if="store.running"
          class="icon-action"
          circle
          size="small"
          title="停止"
          @click="stop"
        >
          <el-icon><VideoPause /></el-icon>
        </el-button>

        <el-popover
          v-model:visible="historyVisible"
          placement="bottom-end"
          :width="320"
          trigger="click"
        >
          <template #reference>
            <el-button class="icon-action" circle size="small" title="会话历史">
              <el-icon><Clock /></el-icon>
            </el-button>
          </template>

          <div class="history-panel">
            <div class="history-head">
              <strong>会话历史</strong>
              <span class="history-count">{{ store.sessions.length }}</span>
              <el-button size="small" type="primary" plain @click="createFromHistory">新建</el-button>
            </div>

            <div class="history-list">
              <div v-if="!store.sessions.length" class="session-empty">还没有会话</div>
              <div
                v-for="session in store.sessions"
                :key="session.id"
                class="history-item"
                :class="{ active: store.current?.id === session.id }"
                @click="selectFromHistory(session)"
              >
                <span class="status-dot" :class="statusClass(session)"></span>
                <div class="history-main">
                  <span class="history-name">{{ session.title }}</span>
                  <span class="history-meta">{{ session.model }} · {{ formatTime(session.lastActiveAt) }}</span>
                </div>
                <el-dropdown trigger="click" @command="(cmd) => sessionCommand(cmd, session)">
                  <el-button link size="small" @click.stop>···</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="rename">重命名</el-dropdown-item>
                      <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </div>
          </div>
        </el-popover>

        <el-button class="icon-action" circle size="small" title="新建会话" @click="newSession">
          <el-icon><Plus /></el-icon>
        </el-button>
      </div>
    </header>

    <div v-if="store.historyRun" class="history-banner">
      <span class="history-tag">历史执行</span>
      <span class="history-time">{{ formatDateTime(store.historyRun.startedAt) }}</span>
      <span class="history-prompt" :title="store.historyRun.prompt">{{ store.historyRun.prompt }}</span>
      <el-button link size="small" @click="store.exitHistory()">返回当前</el-button>
    </div>

    <div ref="scrollEl" class="messages">
      <div v-if="!store.current" class="chat-empty">
        <div class="empty-mark">DS</div>
        <p>选择或创建一个会话，开始与 Agent 协作</p>
        <p class="muted">点击右上角 + 新建会话</p>
      </div>

      <template v-else>
        <div v-if="!items.length" class="chat-empty">
          <div class="empty-mark">DS</div>
          <p>描述你的任务，Agent 会读取工作区文件并执行</p>
        </div>

        <div v-for="item in items" :key="item.id" class="msg" :class="`msg-${item.kind}`">
          <template v-if="item.kind === 'user'">
            <div class="bubble user-bubble">{{ item.text }}</div>
          </template>

          <template v-else-if="item.kind === 'assistant'">
            <div class="avatar">DS</div>
            <div class="assistant-body">
              <el-collapse v-if="item.reasoning" class="reasoning">
                <el-collapse-item title="推理过程" name="r">
                  <div class="reasoning-text">{{ item.reasoning }}</div>
                </el-collapse-item>
              </el-collapse>
              <TypewriterText :text="item.text" :enabled="isFresh(item)" />
              <span v-if="item.interrupted" class="interrupted">（已中断）</span>
            </div>
          </template>

          <template v-else-if="item.kind === 'tool'">
            <div class="avatar tool-avatar">⚙</div>
            <div class="assistant-body">
              <ToolCard :item="item" />
            </div>
          </template>

          <template v-else-if="item.kind === 'approval' || item.kind === 'question'">
            <div class="assistant-body full">
              <ApprovalCard :item="item" />
            </div>
          </template>

          <template v-else>
            <div class="notice">{{ item.text }}</div>
          </template>
        </div>

        <div v-if="store.running && !hasRunningTool" class="thinking">
          <span class="bubble-dot"></span><span class="bubble-dot"></span><span class="bubble-dot"></span>
          <span class="thinking-text">Agent 正在处理…</span>
        </div>
      </template>
    </div>

    <div class="composer">
      <div class="composer-box">
        <el-input
          v-model="draft"
          type="textarea"
          :rows="3"
          resize="none"
          :disabled="!store.current || !!store.historyRun"
          :placeholder="
            store.historyRun
              ? '正在查看历史执行，返回当前后继续对话'
              : '描述任务，Enter 发送，Shift+Enter 换行'
          "
          @keydown="onKeydown"
        />
        <div class="composer-bar">
          <div class="cmd-row">
            <el-button link size="small" :disabled="!!store.historyRun" @click="insert('/plan ')">/plan</el-button>
            <el-button link size="small" :disabled="!!store.historyRun" @click="insert('/permission ')">/permission</el-button>
            <el-button link size="small" :disabled="!!store.historyRun" @click="insert('/compact')">/compact</el-button>
            <el-button link size="small" :disabled="!!store.historyRun" @click="insert('/goal ')">/goal</el-button>
          </div>
          <el-button
            type="primary"
            size="small"
            :loading="sending"
            :disabled="!store.current || !!store.historyRun || !draft.trim()"
            @click="send"
          >
            发送
          </el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Clock, Plus, VideoPause } from '@element-plus/icons-vue'
import { usePlatformStore } from '../stores/platform'
import { formatDateTime } from '../format'
import TypewriterText from './TypewriterText.vue'
import ToolCard from './ToolCard.vue'
import ApprovalCard from './ApprovalCard.vue'

const store = usePlatformStore()
const draft = ref('')
const sending = ref(false)
const scrollEl = ref(null)
const historyVisible = ref(false)

const items = computed(() => store.chatItems)
const hasRunningTool = computed(() =>
  items.value.some((item) => item.kind === 'tool' && item.status === 'running')
)

watch(
  () => [items.value.length, store.running],
  async () => {
    await nextTick()
    if (scrollEl.value) {
      scrollEl.value.scrollTop = scrollEl.value.scrollHeight
    }
  },
  { deep: false }
)

watch(
  () => store.current?.id,
  () => {
    historyVisible.value = false
  }
)

function isFresh(item) {
  return item.last && item.time && Date.now() - item.time < 30000
}

function onKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    send()
  }
}

function insert(text) {
  if (store.historyRun) return
  draft.value = draft.value ? `${draft.value}${text}` : text
}

async function send() {
  if (store.historyRun) return
  const text = draft.value.trim()
  if (!text || sending.value) return
  sending.value = true
  try {
    draft.value = ''
    await store.send(text)
  } catch (e) {
    ElMessage.error(e.message)
    draft.value = text
  } finally {
    sending.value = false
  }
}

async function stop() {
  try {
    await store.stop()
    ElMessage.info('已停止当前任务，可继续对话')
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function newSession() {
  historyVisible.value = false
  try {
    await store.createSession('新会话')
    draft.value = ''
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function createFromHistory() {
  newSession()
}

function selectFromHistory(session) {
  historyVisible.value = false
  openSession(session)
}

async function openSession(session) {
  if (store.current?.id === session.id) return
  try {
    await store.selectSession(session)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function sessionCommand(command, session) {
  if (command === 'rename') {
    try {
      const { value } = await ElMessageBox.prompt('新的会话名称', '重命名', {
        inputValue: session.title,
        inputValidator: (input) => (input && input.trim() ? true : '名称不能为空')
      })
      await store.renameSession(session.id, value)
    } catch (e) {
      // cancelled
    }
    return
  }
  if (command === 'delete') {
    try {
      await ElMessageBox.confirm('删除会话将同时删除其工作区和历史事件', '删除会话', { type: 'warning' })
      await store.deleteSession(session.id)
      historyVisible.value = false
    } catch (e) {
      // cancelled
    }
  }
}

function statusClass(session) {
  if (session.running) return 'running'
  if (session.status === 'INTERRUPTED') return 'warn'
  if (session.status === 'ERROR') return 'error'
  return 'idle'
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
.chat-pane {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--panel);
}

.chat-topbar {
  flex: 0 0 50px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 10px 0 14px;
  border-bottom: 1px solid var(--border-soft);
  background: var(--panel);
}

.chat-heading {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 7px;
}

.chat-heading h3 {
  margin: 0;
  color: var(--heading);
  font-size: 13.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-status {
  width: 7px;
  height: 7px;
  flex: 0 0 7px;
  border-radius: 50%;
  background: #c3cbd7;
}

.chat-status.running {
  background: var(--ok);
  box-shadow: 0 0 6px rgba(47, 158, 104, 0.5);
}

.model-tag {
  flex: 0 0 auto;
  padding: 1px 5px;
  border: 1px solid var(--border);
  border-radius: 4px;
  color: var(--text-dim);
  font-size: 10px;
  white-space: nowrap;
}

.chat-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex: 0 0 auto;
}

.icon-action {
  width: 26px !important;
  height: 26px !important;
  padding: 0 !important;
  color: var(--text-dim);
  border-color: var(--border);
  background: var(--panel);
}

.icon-action:hover {
  color: var(--accent-strong);
  border-color: rgba(77, 107, 254, 0.35);
  background: var(--accent-soft);
}

.history-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.history-head {
  display: flex;
  align-items: center;
  gap: 7px;
}

.history-head strong {
  color: var(--heading);
  font-size: 13px;
}

.history-count {
  min-width: 18px;
  padding: 0 6px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--panel-2);
  color: var(--text-dim);
  font-size: 10px;
  text-align: center;
}

.history-head .el-button {
  margin-left: auto;
}

.history-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 340px;
  overflow: auto;
}

.history-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 8px;
  border-radius: 8px;
  cursor: pointer;
}

.history-item:hover {
  background: var(--panel-2);
}

.history-item.active {
  background: var(--accent-soft);
}

.history-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.history-name {
  color: var(--text);
  font-size: 12.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.history-meta {
  color: var(--text-dim);
  font-size: 10.5px;
}

.session-empty {
  padding: 14px 8px;
  color: var(--text-dim);
  font-size: 12px;
  text-align: center;
}

.status-dot {
  width: 8px;
  height: 8px;
  flex: 0 0 8px;
  border-radius: 50%;
  background: #c3cbd7;
}

.status-dot.running {
  background: var(--ok);
  box-shadow: 0 0 6px rgba(47, 158, 104, 0.45);
}

.status-dot.warn {
  background: var(--warn);
}

.status-dot.error {
  background: var(--err);
}

.history-banner {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 7px;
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

.messages {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 16px 14px 10px;
}

.chat-empty {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 24px;
  color: var(--text-dim);
  text-align: center;
}

.chat-empty p {
  margin: 0;
  font-size: 13px;
}

.chat-empty .muted {
  font-size: 12px;
  opacity: 0.75;
}

.empty-mark {
  width: 44px;
  height: 44px;
  margin-bottom: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
  background: linear-gradient(135deg, #4d6bfe, #7c9bff);
  color: #fff;
  font-weight: 700;
  box-shadow: 0 6px 16px rgba(77, 107, 254, 0.22);
}

.msg {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 16px;
}

.msg-user {
  justify-content: flex-end;
}

.bubble {
  max-width: 88%;
  padding: 9px 12px;
  border-radius: 12px;
  font-size: 13.5px;
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}

.user-bubble {
  border: 1px solid #dfe5ff;
  border-bottom-right-radius: 4px;
  background: #eef2ff;
  color: var(--heading);
}

.avatar {
  width: 26px;
  height: 26px;
  flex: 0 0 26px;
  margin-top: 2px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 7px;
  background: linear-gradient(135deg, #4d6bfe, #7c9bff);
  color: #fff;
  font-size: 10px;
  font-weight: 700;
}

.tool-avatar {
  border: 1px solid #dfe5ff;
  background: #eef2ff;
  color: var(--accent);
  font-size: 13px;
}

/* Keep assistant replies as one continuous transcript, not a card per reply. */
.assistant-body {
  flex: 1;
  min-width: 0;
  padding: 1px 2px 0;
  color: var(--text);
}

.assistant-body.full {
  padding: 0;
}

.reasoning {
  margin-bottom: 6px;
  border: none;
}

.reasoning :deep(.el-collapse-item__header) {
  height: 26px;
  border-bottom: none;
  background: transparent;
  color: var(--text-dim);
  font-size: 12px;
}

.reasoning :deep(.el-collapse-item__wrap) {
  border-bottom: none;
  background: transparent;
}

.reasoning :deep(.el-collapse-item__content) {
  padding-bottom: 6px;
}

.reasoning-text {
  max-height: 180px;
  overflow: auto;
  color: var(--text-dim);
  font-family: var(--mono);
  font-size: 12px;
  white-space: pre-wrap;
}

.interrupted {
  color: var(--warn);
  font-size: 12px;
}

.notice {
  width: 100%;
  padding: 2px 0;
  color: var(--text-dim);
  font-size: 11.5px;
  text-align: center;
}

.thinking {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 4px 8px 10px 36px;
  color: var(--text-dim);
  font-size: 12px;
}

.thinking-text {
  margin-left: 6px;
}

.bubble-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--accent);
  animation: bounce 1.2s infinite ease-in-out;
}

.bubble-dot:nth-child(2) {
  animation-delay: 0.15s;
}

.bubble-dot:nth-child(3) {
  animation-delay: 0.3s;
}

@keyframes bounce {
  0%,
  60%,
  100% {
    opacity: 0.3;
    transform: translateY(0);
  }

  30% {
    opacity: 1;
    transform: translateY(-4px);
  }
}

.composer {
  flex: 0 0 auto;
  padding: 8px 12px 12px;
  background: var(--panel);
}

.composer-box {
  padding: 8px 10px 7px;
  border: 1px solid var(--border);
  border-radius: 14px;
  background: var(--panel);
  box-shadow: 0 6px 18px rgba(21, 36, 67, 0.06);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.composer-box:focus-within {
  border-color: rgba(77, 107, 254, 0.4);
  box-shadow: 0 6px 20px rgba(77, 107, 254, 0.12);
}

.composer-box :deep(.el-textarea__inner) {
  min-height: 62px !important;
  padding: 2px 2px 6px;
  border: none;
  background: transparent !important;
  box-shadow: none !important;
  color: var(--text);
}

.composer-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 2px;
}

.cmd-row {
  display: flex;
  gap: 2px;
}

.muted {
  color: var(--text-dim);
}

@media (max-width: 900px) {
  .messages {
    padding: 10px 8px 6px;
  }

  .msg {
    gap: 6px;
    margin-bottom: 12px;
  }

  .avatar {
    display: none;
  }

  .bubble {
    max-width: 100%;
    padding: 7px 9px;
    font-size: 13px;
  }

  .composer {
    padding: 8px 8px 10px;
  }

  .chat-empty {
    padding: 12px;
  }
}
</style>
