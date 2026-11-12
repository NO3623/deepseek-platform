<template>
  <div class="approval-card">
    <div class="approval-head">
      <span class="badge">{{ isQuestion ? '提问' : '审批' }}</span>
      <strong>{{ title }}</strong>
    </div>

    <template v-if="isQuestion">
      <div v-for="(question, index) in questions" :key="question.id || index" class="question">
        <div class="question-text">{{ question.header || question.question || question.text || `问题 ${index + 1}` }}</div>
        <div v-if="question.detail" class="question-detail">{{ question.detail }}</div>
        <el-radio-group v-model="answers[questionKey(question, index)]" class="options">
          <el-radio
            v-for="(option, optIndex) in question.options || []"
            :key="optIndex"
            :value="option.label || option.value || String(optIndex)"
          >
            <div class="option">
              <span>{{ option.label || option.value || option }}</span>
              <small v-if="option.description">{{ option.description }}</small>
            </div>
          </el-radio>
        </el-radio-group>
      </div>
      <div class="approval-actions">
        <el-button size="small" type="primary" @click="submitAnswers">提交</el-button>
        <el-button size="small" @click="cancel">关闭</el-button>
      </div>
    </template>

    <template v-else>
      <div class="approval-body">
        <p class="tool">{{ payload.toolName || payload.tool || '需要授权' }}</p>
        <p v-if="payload.reason" class="reason">{{ payload.reason }}</p>
      </div>
      <div class="approval-actions">
        <el-button size="small" type="primary" @click="decide('allowed-once')">允许一次</el-button>
        <el-button size="small" type="danger" plain @click="decide('rejected')">拒绝</el-button>
        <el-button size="small" @click="decide('cancelled')">取消</el-button>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, reactive } from 'vue'
import { ElMessage } from 'element-plus'
import { usePlatformStore } from '../stores/platform'

const props = defineProps({
  item: { type: Object, required: true }
})

const store = usePlatformStore()
const answers = reactive({})

const isQuestion = computed(() => props.item.method === 'user-question/ask')
const payload = computed(() => props.item.payload || {})
const questions = computed(() => payload.value.questions || [])
const title = computed(() =>
  isQuestion.value ? 'Agent 需要你的确认' : `请求执行 ${payload.value.toolName || '工具操作'}`
)

function questionKey(question, index) {
  return question.id || `q-${index}`
}

async function decide(outcome) {
  try {
    await store.decide(props.item.requestId, { outcome })
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function submitAnswers() {
  const result = questions.value.map((question, index) => ({
    id: question.id || questionKey(question, index),
    selected: answers[questionKey(question, index)] ? [answers[questionKey(question, index)]] : []
  }))
  try {
    await store.decide(props.item.requestId, { answers: result })
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function cancel() {
  try {
    await store.decide(props.item.requestId, { cancelled: true })
  } catch (e) {
    ElMessage.error(e.message)
  }
}
</script>

<style scoped>
.approval-card {
  border: 1px solid rgba(217, 138, 31, 0.35);
  background: #fffaf0;
  border-radius: 10px;
  padding: 10px 12px;
  margin: 8px 0;
}

.approval-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.badge {
  font-size: 10px;
  padding: 2px 6px;
  border-radius: 4px;
  background: rgba(217, 138, 31, 0.14);
  color: #a16207;
}

.approval-body {
  margin: 8px 0;
  font-size: 12.5px;
}

.tool {
  margin: 0;
  font-family: var(--mono);
  color: #8a5200;
}

.reason {
  margin: 4px 0 0;
  color: var(--text-dim);
  font-size: 12px;
}

.approval-actions {
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  margin-top: 8px;
}

.question {
  margin-top: 10px;
}

.question-text {
  font-size: 13px;
  margin-bottom: 4px;
}

.question-detail {
  color: var(--text-dim);
  font-size: 12px;
  margin-bottom: 6px;
}

.options {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
}

.option {
  display: flex;
  flex-direction: column;
}

.option small {
  color: var(--text-dim);
  font-size: 11px;
}
</style>
