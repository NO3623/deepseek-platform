<template>
  <div class="sql-node" :class="data.kind">
    <Handle type="target" :position="Position.Top" class="node-handle" />

    <div class="node-row">
      <div class="node-badge">{{ data.kind === 'table' ? '表' : 'SQL' }}</div>
      <div class="node-main">
        <span class="node-label" :title="data.label">{{ data.label }}</span>
        <span class="node-sub">
          <template v-if="data.kind === 'job'">
            {{ data.statements }} 条语句 · {{ (data.inputs || []).length }} 入 / {{ (data.outputs || []).length }} 出
          </template>
          <template v-else>数据表</template>
        </span>
      </div>
    </div>

    <div v-if="data.kind === 'job'" class="node-actions">
      <button type="button" class="node-action nodrag nopan" @click.stop="emit('lineage')">
        加工关系
      </button>
      <button type="button" class="node-action nodrag nopan" @click.stop="emit('analysis')">
        思考过程
      </button>
    </div>

    <Handle type="source" :position="Position.Bottom" class="node-handle" />
  </div>
</template>

<script setup>
import { Handle, Position } from '@vue-flow/core'

defineProps({
  data: { type: Object, required: true },
  id: { type: String, default: '' }
})

const emit = defineEmits(['lineage', 'analysis'])
</script>

<style scoped>
.sql-node {
  display: flex;
  flex-direction: column;
  gap: 7px;
  min-width: 196px;
  max-width: 236px;
  padding: 8px 10px;
  border-radius: 10px;
  border: 1px solid var(--border);
  background: var(--panel);
  box-shadow: var(--shadow-card);
}

.node-row {
  display: flex;
  align-items: center;
  gap: 9px;
}

.sql-node.table {
  border-color: rgba(77, 107, 254, 0.35);
  background: #f8faff;
}

.sql-node.job {
  border-color: rgba(217, 138, 31, 0.35);
  background: #fffaf2;
}

.node-badge {
  flex: 0 0 auto;
  width: 28px;
  height: 28px;
  border-radius: 7px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.3px;
}

.table .node-badge {
  background: rgba(77, 107, 254, 0.12);
  color: var(--accent-strong);
}

.job .node-badge {
  background: rgba(217, 138, 31, 0.14);
  color: #a16207;
}

.node-main {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.node-label {
  color: var(--heading);
  font-size: 12.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-sub {
  color: var(--text-dim);
  font-size: 10.5px;
  white-space: nowrap;
}

.node-actions {
  display: flex;
  gap: 6px;
  padding-top: 6px;
  border-top: 1px solid rgba(217, 138, 31, 0.18);
}

.node-action {
  flex: 1;
  padding: 3px 0;
  border: 1px solid var(--border);
  border-radius: 6px;
  background: var(--panel);
  color: var(--text-dim);
  font-family: inherit;
  font-size: 10.5px;
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease, background 0.15s ease;
}

.node-action:hover {
  color: var(--accent-strong);
  border-color: rgba(77, 107, 254, 0.35);
  background: var(--accent-soft);
}

.node-handle {
  width: 7px;
  height: 7px;
  background: #c3cde0;
  border: 1px solid #ffffff;
}
</style>
