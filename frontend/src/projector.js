function contentText(message) {
  const content = Array.isArray(message) ? message : message && message.content
  if (!Array.isArray(content)) {
    return ''
  }
  return content
    .filter((block) => block && block.type === 'text')
    .map((block) => block.text || '')
    .join('')
}

function reasoningText(message) {
  const content = Array.isArray(message) ? message : message && message.content
  if (!Array.isArray(content)) {
    return ''
  }
  return content
    .filter((block) => block && (block.type === 'reasoning' || block.type === 'thinking'))
    .map((block) => block.text || block.thinking || '')
    .join('')
}

function hasToolCall(message) {
  const content = Array.isArray(message) ? message : message && message.content
  return Array.isArray(content) && content.some((block) => block && block.type === 'tool-call')
}

function parseArguments(raw) {
  if (raw == null) {
    return ''
  }
  if (typeof raw === 'object') {
    return JSON.stringify(raw, null, 2)
  }
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch (e) {
    return String(raw)
  }
}

function summarizeArgs(raw) {
  if (raw == null) {
    return ''
  }
  let value = raw
  if (typeof raw === 'string') {
    try {
      value = JSON.parse(raw)
    } catch (e) {
      return raw.slice(0, 120)
    }
  }
  if (value && typeof value === 'object') {
    const preferred = value.path || value.file_path || value.command || value.query || value.pattern || value.url
    if (preferred) {
      return String(preferred).slice(0, 140)
    }
  }
  return JSON.stringify(value).slice(0, 140)
}

/**
 * The harness injects its own runtime/time context as `user/message` events.
 * Only messages the human actually typed may surface as user bubbles.
 */
function isUserAuthored(data) {
  const kind = data && data.source && data.source.kind
  return !kind || kind === 'user'
}

/**
 * Turns the durable session event stream into chat items.
 * The same function is used for live events and for replay after reconnect.
 */
export function projectChat(events, approvals = [], optimistic = []) {
  const items = []
  const tools = new Map()
  const turnStarts = new Map()
  let lastTool = null
  let workflowTurn = false
  let activeTurn = null

  for (const event of events) {
    const data = event.data || {}
    if (event.type === 'user/message' && isUserAuthored(data)) {
      const text = contentText(data.message || data.content)
      if (text.startsWith('[[WORKFLOW_STAGE:')) {
        workflowTurn = true
        continue
      }
      if (workflowTurn) workflowTurn = false
    }
    if (workflowTurn) {
      if (event.type === 'turn/end') workflowTurn = false
      continue
    }
    if (event.type === 'turn/start') {
      activeTurn = data.turn ?? activeTurn
      if (activeTurn != null) turnStarts.set(String(activeTurn), event.time)
      continue
    }
    switch (event.type) {
      case 'user/message': {
        if (!isUserAuthored(data)) {
          break
        }
        const text = contentText(data.message || data.content)
        if (text) {
          const turn = data.turn ?? activeTurn
          items.push({
            id: `u-${event.seq}`,
            kind: 'user',
            text,
            time: event.time,
            turn,
            turnStartedAt: turn == null ? null : turnStarts.get(String(turn)) ?? null
          })
        }
        break
      }
      case 'assistant/message': {
        const text = contentText(data.message)
        const reasoning = reasoningText(data.message)
        if (text || reasoning) {
          items.push({
            id: `a-${event.seq}`,
            kind: 'assistant',
            text,
            reasoning,
            hasToolCall: hasToolCall(data.message),
            interrupted: Boolean(data.interrupted),
            time: event.time,
            turn: data.turn ?? activeTurn,
            step: data.step,
            last: false
          })
        }
        break
      }
      case 'tool/call': {
        const item = {
          id: `t-${data.callId || event.seq}`,
          kind: 'tool',
          callId: data.callId || `seq-${event.seq}`,
          name: data.name || 'tool',
          args: parseArguments(data.arguments),
          summary: summarizeArgs(data.arguments),
          status: 'running',
          result: '',
          error: '',
          time: event.time,
          turn: data.turn ?? activeTurn,
          step: data.step
        }
        items.push(item)
        tools.set(item.callId, item)
        lastTool = item
        break
      }
      case 'tool/result': {
        const callId = data.callId || data.message?.toolCallId || (data.meta && data.meta.callId)
        const failed = Boolean(data.error) || Boolean(data.message && data.message.isError)
        const target = (callId && tools.get(callId)) || lastTool
        if (target) {
          target.status = failed ? 'error' : 'done'
          target.result = contentText(data.message)
          target.error = failed
            ? ((data.error && (data.error.reason || data.error.code || data.error.name)) || '工具执行失败')
            : ''
        } else {
          items.push({
            id: `tr-${event.seq}`,
            kind: 'notice',
            text: contentText(data.message) || (data.error && data.error.code) || '工具返回结果',
            time: event.time,
            turn: data.turn ?? activeTurn
          })
        }
        break
      }
      case 'workspace/changes': {
        const changes = data.changes || data.files || []
        if (Array.isArray(changes) && changes.length) {
          items.push({
            id: `w-${event.seq}`,
            kind: 'notice',
            text: `工作区更新：${changes.map((c) => c.path || c.name || c).join('、')}`,
            time: event.time,
            turn: data.turn ?? activeTurn
          })
        }
        break
      }
      case 'turn/end': {
        const reason = data.reason && typeof data.reason === 'object' ? data.reason.kind : data.reason
        const turn = data.turn ?? activeTurn
        items.push({
          id: `turn-end-${event.seq}`,
          kind: 'turn-end',
          turn,
          startedAt: turn == null ? null : turnStarts.get(String(turn)) ?? null,
          time: event.time,
          reason: reason || 'completed'
        })
        if (reason && reason !== 'completed') {
          items.push({
            id: `e-${event.seq}`,
            kind: 'notice',
            turn,
            text: `本轮结束：${reason}`,
            time: event.time
          })
        }
        if (turn === activeTurn) activeTurn = null
        break
      }
      default:
        break
    }
  }

  for (const item of optimistic) {
    const echoed = items.some((entry) => entry.kind === 'user' && entry.text === item.text)
    if (!echoed) {
      items.push({ ...item, kind: 'user' })
    }
  }

  const assistantItems = items.filter((item) => item.kind === 'assistant')
  if (assistantItems.length) {
    assistantItems[assistantItems.length - 1].last = true
  }

  for (const approval of approvals) {
    items.push({
      id: `approval-${approval.requestId}`,
      kind: approval.method === 'user-question/ask' ? 'question' : 'approval',
      requestId: approval.requestId,
      method: approval.method,
      payload: approval.payload,
      time: Date.now()
    })
  }

  return items
}

const TURN_KINDS = new Set(['assistant', 'tool'])

/**
 * Merges consecutive assistant/tool parts into one visual turn so a single
 * prompt does not render as several separate AI messages.
 */
export function groupAssistantTurns(items) {
  const result = []
  const turnStarts = new Map()
  let turn = null
  const flush = () => {
    if (turn) {
      const answers = turn.parts.filter((part) =>
        part.kind === 'assistant' && part.text && !part.hasToolCall
      )
      const finalAnswer = answers.length ? answers[answers.length - 1] : null
      const processParts = turn.parts.filter((part) => part !== finalAnswer && part.kind !== 'turn-end')
      if (finalAnswer?.reasoning) {
        processParts.push({
          ...finalAnswer,
          id: `${finalAnswer.id}-reasoning`,
          text: '',
          time: finalAnswer.time
        })
      }
      const tools = turn.parts.flatMap((part) =>
        part.kind === 'tool' ? [part]
          : part.kind === 'tool-group' ? part.tools
            : []
      )
      const processReplies = processParts.filter((part) =>
        part.kind === 'assistant' && Boolean(part.text)
      ).length
      const subagents = tools.filter((tool) =>
        /subagent|delegate|spawn.agent/i.test(String(tool.name || ''))
      ).length
      const normalTools = tools.length - subagents
      const end = [...turn.parts].reverse().find((part) => part.kind === 'turn-end')
      const elapsedMs = end?.startedAt != null
        ? Math.max(0, Number(end.time) - Number(end.startedAt))
        : end && turn.startedAt != null
          ? Math.max(0, Number(end.time) - Number(turn.startedAt))
          : null
      result.push(turn)
      Object.assign(turn, {
        finalAnswer,
        processParts,
        completed: Boolean(end),
        endReason: end?.reason || null,
        startedAt: turn.startedAt ?? end?.startedAt ?? turn.time,
        endedAt: end?.time ?? null,
        elapsedMs,
        toolCount: normalTools,
        subagentCount: subagents,
        processReplyCount: processReplies,
        foldable: Boolean(end && end.reason === 'completed' && finalAnswer)
      })
      turn = null
    }
  }
  for (const item of items) {
    if (item.kind === 'user' && item.turn != null && item.turnStartedAt != null) {
      turnStarts.set(String(item.turn), item.turnStartedAt)
    }
    const isAssistantPart = TURN_KINDS.has(item.kind)
      || item.kind === 'turn-end'
      || (item.kind === 'notice' && turn)
    if (isAssistantPart) {
      const itemTurn = item.turn == null ? null : String(item.turn)
      if (turn && itemTurn != null && turn.turn != null && turn.turn !== itemTurn) {
        flush()
      }
      if (!turn) {
        turn = {
          id: `turn-${item.id}`,
          kind: 'assistant-turn',
          parts: [],
          time: item.time,
          turn: itemTurn,
          startedAt: item.kind === 'turn-end'
            ? item.startedAt
            : (itemTurn != null ? turnStarts.get(itemTurn) : null) ?? item.time
        }
      }
      turn.parts.push(item)
      turn.time = item.time
      if (item.kind === 'user' && item.turnStartedAt != null) turn.startedAt = item.turnStartedAt
      if (turn.startedAt == null && item.kind !== 'turn-end') turn.startedAt = item.time
      if (item.kind === 'turn-end' && item.startedAt != null) turn.startedAt = item.startedAt
      continue
    }
    flush()
    result.push(item)
  }
  flush()
  return result
}

export function projectTodos(events) {
  let todos = []
  for (const event of events) {
    if (event.type === 'todo/write') {
      const data = event.data || {}
      const candidate = data.todos || data.items || (Array.isArray(data) ? data : null)
      if (Array.isArray(candidate)) {
        todos = candidate
      }
    }
  }
  return todos
}

export function projectFlow(events, workspace = []) {
  const nodes = []
  const edges = []
  const toolNodes = new Map()
  let y = 20
  let x = 40
  let previous = null

  const push = (node) => {
    nodes.push(node)
    if (previous) {
      edges.push({
        id: `e-${previous.id}-${node.id}`,
        source: previous.id,
        target: node.id,
        animated: node.data.status === 'running',
        style: { stroke: node.data.status === 'error' ? '#e5484d' : '#9fb0c9' }
      })
    }
    previous = node
  }

  const attached = workspace.filter((entry) => entry.attached)
  if (attached.length) {
    push({
      id: 'input',
      type: 'dsh',
      position: { x, y },
      data: {
        kind: 'input',
        status: 'done',
        label: `输入文件 (${attached.length})`,
        detail: attached.map((entry) => entry.name).join('\n')
      }
    })
    y += 120
  }

  for (const event of events) {
    const data = event.data || {}
    if (event.type === 'user/message') {
      if (!isUserAuthored(data)) {
        continue
      }
      const task = contentText(data.message || data.content).slice(0, 400)
      if (!task) {
        continue
      }
      push({
        id: `task-${event.seq}`,
        type: 'dsh',
        position: { x, y },
        data: { kind: 'task', status: 'done', label: '任务', detail: task }
      })
      y += 120
      continue
    }
    if (event.type === 'assistant/message') {
      const text = contentText(data.message)
      if (!text && !reasoningText(data.message)) {
        continue
      }
      push({
        id: `ai-${event.seq}`,
        type: 'dsh',
        position: { x, y },
        data: { kind: 'assistant', status: 'done', label: '模型响应', detail: text.slice(0, 500) }
      })
      y += 120
      continue
    }
    if (event.type === 'tool/call') {
      const node = {
        id: `tool-${data.callId || event.seq}`,
        type: 'dsh',
        position: { x: x + 220, y },
        data: {
          kind: 'tool',
          status: 'running',
          label: data.name || '工具',
          detail: summarizeArgs(data.arguments)
        }
      }
      push(node)
      toolNodes.set(data.callId || `seq-${event.seq}`, node)
      y += 110
      continue
    }
    if (event.type === 'tool/result') {
      const callId = data.callId || data.message?.toolCallId
      let node = callId ? toolNodes.get(callId) : null
      if (!node) {
        for (const candidate of toolNodes.values()) {
          if (candidate.data.status === 'running') {
            node = candidate
          }
        }
      }
      if (node) {
        const failed = Boolean(data.error) || Boolean(data.message && data.message.isError)
        node.data.status = failed ? 'error' : 'done'
        const output = contentText(data.message)
        if (output) {
          node.data.detail = `${node.data.detail}\n${output.slice(0, 300)}`
        }
      }
      continue
    }
    if (event.type === 'workspace/changes') {
      const changes = data.changes || data.files || []
      if (Array.isArray(changes) && changes.length) {
        push({
          id: `out-${event.seq}`,
          type: 'dsh',
          position: { x, y },
          data: {
            kind: 'output',
            status: 'done',
            label: '产出文件',
            detail: changes.map((c) => c.path || c.name || c).join('\n')
          }
        })
        y += 120
      }
    }
  }

  return { nodes, edges }
}
