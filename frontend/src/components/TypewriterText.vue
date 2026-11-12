<template>
  <MarkdownView v-if="done" :content="text" />
  <div v-else class="typewriter">
    <span>{{ shown }}</span><span class="caret"></span>
  </div>
</template>

<script setup>
import { onMounted, onUnmounted, ref, watch } from 'vue'
import MarkdownView from './MarkdownView.vue'

const props = defineProps({
  text: { type: String, default: '' },
  enabled: { type: Boolean, default: false }
})

const shown = ref(props.enabled ? '' : props.text)
const done = ref(!props.enabled)
let timer = null

function stop() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

function start() {
  stop()
  if (!props.enabled) {
    shown.value = props.text
    done.value = true
    return
  }
  const text = props.text || ''
  const step = Math.max(1, Math.ceil(text.length / 220))
  shown.value = ''
  done.value = false
  let index = 0
  timer = setInterval(() => {
    index = Math.min(text.length, index + step * 3)
    shown.value = text.slice(0, index)
    if (index >= text.length) {
      stop()
      done.value = true
    }
  }, 16)
}

onMounted(start)
onUnmounted(stop)
watch(() => props.text, start)
</script>

<style scoped>
.typewriter {
  white-space: pre-wrap;
  line-height: 1.6;
  font-size: 13.5px;
}

.caret {
  display: inline-block;
  width: 7px;
  height: 14px;
  margin-left: 2px;
  vertical-align: -2px;
  background: var(--accent);
  animation: blink 1s steps(2, start) infinite;
}

@keyframes blink {
  to {
    visibility: hidden;
  }
}
</style>
