<template>
  <div class="module-page">
    <header class="module-head">
      <div>
        <span class="eyebrow">Credentials</span>
        <h1>凭证配置</h1>
        <p>
          模型 Token 和 SSH 公钥只属于当前账号。密钥加密保存，接口读取时只返回脱敏提示；
          平台不会展示或回传明文。
        </p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </header>

    <section class="module-card">
      <div class="module-card-head">
        <div>
          <h2>大模型 Token</h2>
          <p>当前用于保存个人模型访问凭证；平台默认模型路由暂未切换，页面会明确标注该边界。</p>
        </div>
        <el-tag :type="llm.configured ? 'success' : 'info'" effect="plain">
          {{ llm.configured ? '已配置' : '未配置' }}
        </el-tag>
      </div>

      <div v-if="llm.configured" class="status-grid">
        <div class="status-cell">
          <span>供应商</span>
          <strong>{{ llm.provider }}</strong>
        </div>
        <div class="status-cell">
          <span>模型</span>
          <strong>{{ llm.model || '默认' }}</strong>
        </div>
        <div class="status-cell">
          <span>密钥</span>
          <strong class="mono">{{ llm.keyHint }}</strong>
        </div>
        <div class="status-cell">
          <span>更新时间</span>
          <strong>{{ formatDateTime(llm.updatedAt) || '-' }}</strong>
        </div>
      </div>

      <el-form label-position="top" class="form-grid" @submit.prevent="saveLlm">
        <el-form-item label="供应商">
          <el-select v-model="llmForm.provider" class="full">
            <el-option label="OpenCode Go" value="OPENCODE_GO" />
            <el-option label="DeepSeek" value="DEEPSEEK" />
            <el-option label="OpenAI" value="OPENAI" />
            <el-option label="Anthropic" value="ANTHROPIC" />
            <el-option label="其他兼容服务" value="OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="模型名称">
          <el-input v-model="llmForm.model" placeholder="例如 deepseek-v4.1-flash" />
        </el-form-item>
        <el-form-item label="Base URL（可选）" class="span-2">
          <el-input v-model="llmForm.baseUrl" placeholder="https://opencode.ai/inference/go" />
        </el-form-item>
        <el-form-item label="API Key" class="span-2">
          <el-input
            v-model="llmForm.apiKey"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="llm.configured ? '留空则保留现有密钥' : 'sk-...'"
          />
        </el-form-item>
      </el-form>

      <div class="card-actions">
        <span class="module-note">AES-256-GCM 加密存储；当前仅保存凭证，不改变平台模型路由。</span>
        <div class="actions-right">
          <el-button v-if="llm.configured" plain type="danger" @click="removeLlm">删除凭证</el-button>
          <el-button type="primary" :loading="savingLlm" @click="saveLlm">保存凭证</el-button>
        </div>
      </div>
    </section>

    <section class="module-card">
      <div class="module-card-head">
        <div>
          <h2>SSH 公钥</h2>
          <p>只接受公钥，不接收私钥。指纹按 OpenSSH 规则计算，用于后续沙箱或代码仓库访问。</p>
        </div>
        <el-tag effect="plain" type="info">{{ sshKeys.length }} 个</el-tag>
      </div>

      <el-form label-position="top" class="form-grid" @submit.prevent="addKey">
        <el-form-item label="名称">
          <el-input v-model="keyForm.name" maxlength="100" placeholder="例如 工作机 / CI runner" />
        </el-form-item>
        <el-form-item label="公钥内容" class="span-2">
          <el-input
            v-model="keyForm.publicKey"
            type="textarea"
            :rows="3"
            resize="vertical"
            placeholder="ssh-ed25519 AAAAC3Nza... user@host"
          />
        </el-form-item>
      </el-form>

      <div class="card-actions">
        <span class="module-note">支持 ssh-rsa、ssh-ed25519、ecdsa-sha2-* 等 OpenSSH 公钥格式。</span>
        <el-button type="primary" :loading="addingKey" @click="addKey">添加公钥</el-button>
      </div>

      <div v-if="sshKeys.length" class="key-list">
        <div v-for="key in sshKeys" :key="key.id" class="key-row">
          <div class="key-main">
            <strong>{{ key.name }}</strong>
            <span class="key-meta mono">{{ key.keyType }} · {{ key.fingerprint }}</span>
            <span class="key-raw mono" :title="key.publicKey">{{ key.publicKey }}</span>
          </div>
          <div class="key-side">
            <span class="key-time">{{ formatDateTime(key.createdAt) }}</span>
            <el-button link type="danger" size="small" @click="removeKey(key)">删除</el-button>
          </div>
        </div>
      </div>
      <div v-else class="empty-inline">还没有 SSH 公钥。添加后可用于后续沙箱执行和仓库访问。</div>
    </section>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api'
import { formatDateTime } from '../format'

const loading = ref(false)
const savingLlm = ref(false)
const addingKey = ref(false)

const llm = ref({
  configured: false,
  provider: null,
  baseUrl: null,
  model: null,
  keyHint: null,
  updatedAt: null
})

const llmForm = reactive({
  provider: 'OPENCODE_GO',
  baseUrl: '',
  model: '',
  apiKey: ''
})

const sshKeys = ref([])
const keyForm = reactive({ name: '', publicKey: '' })

async function load() {
  loading.value = true
  try {
    const [credential, keys] = await Promise.all([api.llmCredential(), api.sshKeys()])
    llm.value = credential
    if (credential.configured) {
      llmForm.provider = credential.provider || 'OPENCODE_GO'
      llmForm.baseUrl = credential.baseUrl || ''
      llmForm.model = credential.model || ''
    }
    sshKeys.value = keys
  } catch (e) {
    ElMessage.error(e.message || '加载凭证失败')
  } finally {
    loading.value = false
  }
}

async function saveLlm() {
  if (!llm.value.configured && !llmForm.apiKey.trim()) {
    ElMessage.warning('首次配置必须填写 API Key')
    return
  }
  savingLlm.value = true
  try {
    const saved = await api.saveLlmCredential({
      provider: llmForm.provider,
      baseUrl: llmForm.baseUrl.trim(),
      model: llmForm.model.trim(),
      apiKey: llmForm.apiKey.trim()
    })
    llm.value = saved
    llmForm.apiKey = ''
    ElMessage.success('模型凭证已保存')
  } catch (e) {
    ElMessage.error(e.message || '保存模型凭证失败')
  } finally {
    savingLlm.value = false
  }
}

async function removeLlm() {
  try {
    await ElMessageBox.confirm('删除后需要重新填写 API Key，确定删除吗？', '删除模型凭证', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await api.deleteLlmCredential()
    llm.value = { configured: false, provider: null, baseUrl: null, model: null, keyHint: null, updatedAt: null }
    llmForm.apiKey = ''
    ElMessage.success('模型凭证已删除')
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

async function addKey() {
  if (!keyForm.name.trim() || !keyForm.publicKey.trim()) {
    ElMessage.warning('请填写公钥名称和内容')
    return
  }
  addingKey.value = true
  try {
    const created = await api.addSshKey({
      name: keyForm.name.trim(),
      publicKey: keyForm.publicKey.trim()
    })
    sshKeys.value = [created, ...sshKeys.value]
    keyForm.name = ''
    keyForm.publicKey = ''
    ElMessage.success('SSH 公钥已添加')
  } catch (e) {
    ElMessage.error(e.message || '添加公钥失败')
  } finally {
    addingKey.value = false
  }
}

async function removeKey(key) {
  try {
    await ElMessageBox.confirm(`删除公钥“${key.name}”？`, '删除 SSH 公钥', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await api.deleteSshKey(key.id)
    sshKeys.value = sshKeys.value.filter((item) => item.id !== key.id)
    ElMessage.success('公钥已删除')
  } catch (e) {
    ElMessage.error(e.message || '删除公钥失败')
  }
}

onMounted(load)
</script>

<style scoped>
.full {
  width: 100%;
}

.status-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 16px;
}

.status-cell {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 11px 13px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel-2);
}

.status-cell span {
  color: var(--text-dim);
  font-size: 10px;
}

.status-cell strong {
  overflow: hidden;
  color: var(--heading);
  font-size: 12px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.card-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 6px;
}

.actions-right {
  display: flex;
  gap: 8px;
  flex: 0 0 auto;
}

.key-list {
  margin-top: 14px;
  border-top: 1px solid var(--border-soft);
}

.key-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 2px;
  border-bottom: 1px solid var(--border-soft);
}

.key-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.key-main strong {
  color: var(--heading);
  font-size: 12.5px;
}

.key-meta {
  color: var(--text-dim);
  font-size: 10px;
}

.key-raw {
  overflow: hidden;
  max-width: 620px;
  color: #8a93a3;
  font-size: 10px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.key-side {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 0 0 auto;
}

.key-time {
  color: var(--text-dim);
  font-size: 10.5px;
}

@media (max-width: 860px) {
  .status-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .card-actions {
    flex-direction: column;
    align-items: stretch;
  }

  .actions-right {
    justify-content: flex-end;
  }
}
</style>
