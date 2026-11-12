<template>
  <div class="flow-node" :class="[data.status, data.kind]">
    <div class="node-head">
      <span class="node-kind">{{ kindLabel }}</span>
      <span class="node-status">
        <i v-if="data.status === 'running'" class="spinner"></i>
        {{ statusLabel }}
      </span>
    </div>
    <div class="node-label">{{ data.label }}</div>
    <div v-if="data.detail" class="node-detail">{{ firstLine }}</div>
    <Handle type="target" :position="Position.Top" />
    <Handle type="source" :position="Position.Bottom" />
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { Handle, Position } from '@vue-flow/core'

const props = defineProps({
  data: { type: Object, required: true }
})

const kindLabel = computed(
  () =>
    ({
      input: '输入文件',
      task: '任务',
      assistant: '模型',
      tool: '工具',
      output: '产出'
    })[props.data.kind] || props.data.kind
)

const statusLabel = computed(
  () =>
    ({
      running: '执行中',
      done: '完成',
      error: '失败',
      pending: '等待'
    })[props.data.status] || ''
)

const firstLine = computed(() => {
  const text = String(props.data.detail || '').split('\n').find((line) => line.trim())
  return text ? text.slice(0, 80) : ''
})
</script>

<style scoped>
.flow-node {
  min-width: 190px;
  max-width: 260px;
  border-radius: 10px;
  border: 1px solid var(--border);
  background: var(--panel);
  padding: 9px 11px;
  box-shadow: var(--shadow-card);
  font-size: 12px;
}

.flow-node.running {
  border-color: rgba(77, 107, 254, 0.7);
  box-shadow: 0 0 0 3px rgba(77, 107, 254, 0.1);
}

.flow-node.done {
  border-color: rgba(47, 158, 104, 0.3);
}

.flow-node.error {
  border-color: rgba(229, 72, 77, 0.55);
}

.flow-node.tool {
  background: var(--panel-2);
}

.node-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 4px;
}

.node-kind {
  color: var(--text-dim);
  font-size: 10px;
  letter-spacing: 0.4px;
  text-transform: uppercase;
}

.node-status {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--text-dim);
  font-size: 10px;
}

.running .node-status {
  color: var(--accent);
}

.done .node-status {
  color: var(--ok);
}

.error .node-status {
  color: var(--err);
}

.node-label {
  color: var(--text);
  font-weight: 600;
  font-size: 12.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-detail {
  margin-top: 3px;
  color: var(--text-dim);
  font-family: var(--mono);
  font-size: 11px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.spinner {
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
