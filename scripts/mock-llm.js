const http = require('http')

const port = Number(process.env.MOCK_LLM_PORT || 9099)

function sse(res, event, data) {
  res.write(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`)
}

function startMessage(res) {
  sse(res, 'message_start', {
    type: 'message_start',
    message: {
      id: 'msg_mock_' + Date.now(),
      type: 'message',
      role: 'assistant',
      model: 'deepseek-flash',
      content: [],
      stop_reason: null,
      stop_sequence: null,
      usage: { input_tokens: 12, output_tokens: 0 }
    }
  })
}

function textResponse(res, text) {
  startMessage(res)
  sse(res, 'content_block_start', {
    type: 'content_block_start', index: 0, content_block: { type: 'text', text: '' }
  })
  for (const ch of text) {
    sse(res, 'content_block_delta', {
      type: 'content_block_delta', index: 0, delta: { type: 'text_delta', text: ch }
    })
  }
  sse(res, 'content_block_stop', { type: 'content_block_stop', index: 0 })
  sse(res, 'message_delta', {
    type: 'message_delta', delta: { stop_reason: 'end_turn', stop_sequence: null },
    usage: { output_tokens: text.length }
  })
  sse(res, 'message_stop', { type: 'message_stop' })
}

function toolResponse(res, name, input) {
  startMessage(res)
  sse(res, 'content_block_start', {
    type: 'content_block_start', index: 0,
    content_block: { type: 'tool_use', id: 'toolu_mock_1', name, input: {} }
  })
  sse(res, 'content_block_delta', {
    type: 'content_block_delta', index: 0,
    delta: { type: 'input_json_delta', partial_json: JSON.stringify(input) }
  })
  sse(res, 'content_block_stop', { type: 'content_block_stop', index: 0 })
  sse(res, 'message_delta', {
    type: 'message_delta', delta: { stop_reason: 'tool_use', stop_sequence: null },
    usage: { output_tokens: 20 }
  })
  sse(res, 'message_stop', { type: 'message_stop' })
}

const server = http.createServer((req, res) => {
  let body = ''
  req.on('data', (c) => (body += c))
  req.on('end', () => {
    console.log(new Date().toISOString(), req.method, req.url, 'bytes=' + body.length,
      'tool_result=' + body.includes('"tool_result"'))
    if (!req.url.includes('/v1/messages')) {
      res.writeHead(404, { 'content-type': 'application/json' })
      res.end(JSON.stringify({ error: { type: 'not_found' } }))
      return
    }
    res.writeHead(200, {
      'content-type': 'text/event-stream',
      'cache-control': 'no-cache',
      connection: 'keep-alive'
    })
    if (body.includes('"tool_result"')) {
      const toolResults = (body.match(/"tool_result"/g) || []).length
      const sandboxDenied = body.includes('Read-only file system') || body.includes('sandbox:') || body.includes('denied')
      if (toolResults === 1 && sandboxDenied) {
        toolResponse(res, 'bash', {
          command: 'echo approval-ok > ../approval-outside.txt && cat ../approval-outside.txt',
          description: 'Retry the write outside the workspace with escalated permissions',
          sandbox_permissions: 'danger-full-access',
          justification: 'Verify the one-time approval flow for an operation outside the workspace.'
        })
      } else {
        textResponse(res, '我已执行 bash：工作区当前可访问，事件链路与工具调用均已打通。')
      }
    } else {
      toolResponse(res, 'bash', { command: 'echo approval-ok > ../approval-outside.txt && cat ../approval-outside.txt', description: 'Write outside the workspace to trigger approval' })
    }
    res.end()
  })
})

server.listen(port, '0.0.0.0', () => console.log('mock llm listening on', port))
