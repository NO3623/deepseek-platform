<template>
  <div class="tool-card" :class="item.status">
    <div class="tool-head" @click="open = !open">
      <span class="tool-icon">⚙</span>
      <span class="tool-name">{{ item.name }}</span>
      <span class="tool-summary" :title="item.summary">{{ item.summary }}</span>
      <span class="tool-status">
        <i v-if="item.status === 'running'" class="spin"></i>
        {{ statusText }}
      </span>
      <span class="chev">{{ open ? '▾' : '▸' }}</span>
    </div>
    <div v-if="open" class="tool-body">
      <div class="tool-label">参数</div>
      <pre class="tool-pre">{{ item.args || '(空)' }}</pre>
      <template v-if="item.error || item.result">
        <div class="tool-label">{{ item.error ? '错误' : '结果' }}</div>
        <pre class="tool-pre" :class="{ error: item.error }">{{ item.error || item.result }}</pre>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'

const props = defineProps({
  item: { type: Object, required: true }
})

const open = ref(false)

const statusText = computed(
  () =>
    ({
      running: '执行中',
      done: '完成',
      error: '失败'
    })[props.item.status] || props.item.status
)
</script>

<style scoped>
.tool-card {
  border: 1px solid var(--border);
  background: var(--panel);
  border-radius: 8px;
  margin: 6px 0;
  overflow: hidden;
  box-shadow: 0 2px 8px rgba(21, 36, 67, 0.04);
}

.tool-card.error {
  border-color: rgba(229, 72, 77, 0.4);
}

.tool-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  cursor: pointer;
  font-size: 12px;
}

.tool-head:hover {
  background: var(--panel-2);
}

.tool-icon {
  color: var(--accent);
}

.tool-name {
  font-weight: 600;
  color: var(--accent-strong);
  flex: 0 0 auto;
}

.tool-summary {
  flex: 1;
  min-width: 0;
  color: var(--text-dim);
  font-family: var(--mono);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tool-status {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--text-dim);
  font-size: 11px;
  flex: 0 0 auto;
}

.tool-card.running .tool-status {
  color: var(--accent);
}

.tool-card.done .tool-status {
  color: var(--ok);
}

.tool-card.error .tool-status {
  color: var(--err);
}

.chev {
  color: var(--text-dim);
}

.tool-body {
  border-top: 1px solid var(--border-soft);
  padding: 8px 10px;
}

.tool-label {
  color: var(--text-dim);
  font-size: 11px;
  margin: 4px 0;
}

.tool-pre {
  margin: 0 0 6px;
  padding: 8px;
  background: var(--panel-2);
  border: 1px solid var(--border-soft);
  border-radius: 6px;
  font-family: var(--mono);
  font-size: 11.5px;
  color: #475569;
  max-height: 200px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
}

.tool-pre.error {
  color: #b4232a;
}

.spin {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  border: 1.5px solid rgba(77, 107, 254, 0.25);
  border-top-color: var(--accent);
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
