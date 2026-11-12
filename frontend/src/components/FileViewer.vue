<template>
  <el-dialog
    v-model="visible"
    :title="file?.name || '文件查看'"
    width="min(1000px, 92vw)"
    top="5vh"
    append-to-body
    class="file-viewer"
    @opened="mountEditor"
    @closed="onClosed"
  >
    <div class="viewer-meta">
      <span v-if="file">{{ formatSize(file.size) }}</span>
      <span class="readonly-tag">只读</span>
      <span v-if="file" class="viewer-path" :title="file.name">{{ file.name }}</span>
    </div>

    <div v-loading="loading" class="viewer-body">
      <div v-if="error" class="viewer-error">{{ error }}</div>
      <div v-else ref="editorHost" class="viewer-editor"></div>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { basicSetup } from 'codemirror'
import { EditorState } from '@codemirror/state'
import { EditorView } from '@codemirror/view'
import { sql } from '@codemirror/lang-sql'
import { api } from '../api'

const MAX_BYTES = 2 * 1024 * 1024

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  file: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue'])

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value)
})
const loading = ref(false)
const error = ref('')
const content = ref(null)
const editorHost = ref(null)

let view = null

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      destroyEditor()
      load()
    }
  }
)

watch(
  () => props.file?.id,
  () => {
    if (visible.value) {
      destroyEditor()
      load()
    }
  }
)

onBeforeUnmount(destroyEditor)

async function load() {
  content.value = null
  error.value = ''
  const file = props.file
  if (!file?.id) {
    error.value = '文件不存在'
    return
  }
  if (file.size > MAX_BYTES) {
    error.value = '文件超过 2 MB，暂不支持在线查看'
    return
  }

  loading.value = true
  try {
    const response = await fetch(api.fileContentUrl(file.id), { credentials: 'include' })
    if (response.status === 401) {
      throw new Error('访问令牌已失效，请重新打开专属访问链接')
    }
    if (!response.ok) {
      throw new Error(`读取文件失败 (${response.status})`)
    }
    const text = await response.text()
    content.value = text.replace(/^\uFEFF/, '')
    await nextTick()
    if (visible.value) {
      mountEditor()
    }
  } catch (e) {
    error.value = e.message || '读取文件失败'
  } finally {
    loading.value = false
  }
}

function mountEditor() {
  if (!editorHost.value || content.value == null) return
  destroyEditor()
  const extensions = [
    basicSetup,
    EditorState.readOnly.of(true),
    EditorView.editable.of(false),
    EditorView.theme({
      '&': { height: '100%', fontSize: '12.5px', backgroundColor: '#ffffff', color: '#202124' },
      '.cm-scroller': { overflow: 'auto', fontFamily: 'var(--mono)' },
      '.cm-gutters': { backgroundColor: '#f7f9fc', color: '#9aa3b2', borderRight: '1px solid #eef1f6' },
      '.cm-activeLine': { backgroundColor: '#f4f6fb' },
      '.cm-activeLineGutter': { backgroundColor: '#eef1f6' },
      '&.cm-focused .cm-selectionBackground, .cm-selectionBackground, ::selection': {
        backgroundColor: '#dbe1ff'
      }
    })
  ]
  if (/\.sql$/i.test(props.file?.name || '')) {
    extensions.splice(1, 0, sql())
  }
  view = new EditorView({
    state: EditorState.create({
      doc: content.value,
      extensions
    }),
    parent: editorHost.value
  })
}

function destroyEditor() {
  if (view) {
    view.destroy()
    view = null
  }
}

function onClosed() {
  destroyEditor()
  content.value = null
  error.value = ''
  loading.value = false
}

function formatSize(size) {
  if (!size && size !== 0) return '-'
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(1)} MB`
}
</script>

<style scoped>
.viewer-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 0 8px;
  color: var(--text-dim);
  font-size: 12px;
}

.readonly-tag {
  font-size: 10px;
  border: 1px solid var(--border);
  border-radius: 4px;
  padding: 1px 6px;
}

.viewer-path {
  font-family: var(--mono);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.viewer-body {
  height: min(70vh, 760px);
  min-height: 300px;
  border: 1px solid var(--border);
  border-radius: 8px;
  overflow: hidden;
  background: #ffffff;
}

.viewer-editor {
  height: 100%;
}

.viewer-editor :deep(.cm-editor) {
  height: 100%;
}

.viewer-error {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  color: var(--warn);
  font-size: 13px;
  text-align: center;
}

:global(.file-viewer .el-dialog__body) {
  padding: 0 16px 8px;
}
</style>
