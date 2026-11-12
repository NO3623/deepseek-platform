<template>
  <div class="markdown-body" v-html="html"></div>
</template>

<script setup>
import { computed } from 'vue'
import MarkdownIt from 'markdown-it'
import hljs from 'highlight.js'
import DOMPurify from 'dompurify'

const props = defineProps({
  content: { type: String, default: '' }
})

const md = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true,
  highlight(code, language) {
    if (language && hljs.getLanguage(language)) {
      try {
        return `<pre class="hljs"><code>${hljs.highlight(code, { language }).value}</code></pre>`
      } catch (e) {
        // fall through
      }
    }
    return `<pre class="hljs"><code>${md.utils.escapeHtml(code)}</code></pre>`
  }
})

const html = computed(() => DOMPurify.sanitize(md.render(props.content || '')))
</script>

<style>
.markdown-body {
  line-height: 1.6;
  font-size: 13.5px;
  word-break: break-word;
}

.markdown-body p {
  margin: 0 0 8px;
}

.markdown-body p:last-child {
  margin-bottom: 0;
}

.markdown-body h1,
.markdown-body h2,
.markdown-body h3,
.markdown-body h4 {
  margin: 12px 0 6px;
  font-size: 15px;
}

.markdown-body ul,
.markdown-body ol {
  margin: 6px 0;
  padding-left: 20px;
}

.markdown-body li {
  margin: 2px 0;
}

.markdown-body code {
  font-family: var(--mono);
  font-size: 12px;
  background: #eef1f6;
  padding: 1px 5px;
  border-radius: 4px;
}

.markdown-body pre {
  margin: 8px 0;
  padding: 10px 12px;
  background: var(--panel-2);
  border: 1px solid var(--border-soft);
  border-radius: 8px;
  overflow: auto;
}

.markdown-body pre code {
  background: transparent;
  padding: 0;
  font-size: 12px;
  line-height: 1.5;
}

.markdown-body table {
  border-collapse: collapse;
  margin: 8px 0;
  font-size: 12.5px;
}

.markdown-body th,
.markdown-body td {
  border: 1px solid var(--border);
  padding: 5px 9px;
}

.markdown-body th {
  background: var(--panel-2);
}

.markdown-body blockquote {
  margin: 8px 0;
  padding: 4px 12px;
  border-left: 3px solid var(--accent);
  color: var(--text-dim);
  background: rgba(77, 107, 254, 0.06);
}

.markdown-body a {
  color: var(--accent-strong);
}

.hljs-keyword,
.hljs-selector-tag,
.hljs-built_in {
  color: #7c3aed;
}

.hljs-string,
.hljs-attr {
  color: #15803d;
}

.hljs-number,
.hljs-literal {
  color: #b45309;
}

.hljs-comment {
  color: #94a3b8;
}

.hljs-function,
.hljs-title {
  color: #2563eb;
}
</style>
