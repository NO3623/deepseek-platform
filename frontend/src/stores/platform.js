import { defineStore } from 'pinia'
import { api, ApiError } from '../api'
import { projectChat, projectFlow, projectTodos } from '../projector'

let socket = null
let reconnectTimer = null
let heartbeatTimer = null

function wsUrl() {
  const protocol = window.location.protocol === 'https:' ? 'wss' : 'ws'
  return `${protocol}://${window.location.host}/ws/agent`
}

export const usePlatformStore = defineStore('platform', {
  state: () => ({
    ready: false,
    authError: '',
    error: '',
    me: null,
    models: [],
    files: [],
    fileKeyword: '',
    uploading: false,
    uploadProgress: 0,
    sessions: [],
    current: null,
    events: [],
    workspace: [],
    sqlFlow: { nodes: [], edges: [], files: [], tables: 0, jobs: 0, warnings: [] },
    sqlLoading: false,
    analysisRuns: [],
    historyRun: null,
    workflows: [],
    workflowDetail: null,
    workflowLoading: false,
    approvals: [],
    optimistic: [],
    todos: [],
    running: false,
    connecting: false,
    connected: false,
    reconnectAttempts: 0
  }),

  getters: {
    chatItems: (state) => projectChat(state.events, state.approvals, state.optimistic),
    flow: (state) => projectFlow(state.events, state.workspace),
    pendingTodos: (state) => projectTodos(state.events),
    lastSeq: (state) => (state.events.length ? state.events[state.events.length - 1].seq : 0),
    attachedFiles: (state) => state.workspace.filter((entry) => entry.attached),
    statusLabel: (state) => {
      if (!state.current) return '未选择会话'
      if (state.running) return '运行中'
      switch (state.current.status) {
        case 'INTERRUPTED':
          return '已中断'
        case 'STOPPED':
          return '已停止'
        case 'ERROR':
          return '异常'
        default:
          return '空闲'
      }
    }
  },

  actions: {
    async bootstrap() {
      try {
        const me = await api.me()
        this.me = me.user
        this.models = me.models || []
        this.authError = ''
        if (!this.me.mustChangePassword) {
          await Promise.all([this.loadFiles(), this.loadSessions()])
          if (this.sessions.length && !this.current) {
            await this.selectSession(this.sessions[0])
          }
        }
      } catch (e) {
        if (e instanceof ApiError && e.status === 401) {
          this.authError = e.message
        } else {
          this.error = e.message
        }
      } finally {
        this.ready = true
      }
    },

    async loadFiles() {
      this.files = await api.listFiles(this.fileKeyword)
    },

    async uploadFiles(fileList) {
      if (!fileList || !fileList.length) return
      this.uploading = true
      this.uploadProgress = 0
      try {
        await api.uploadFiles(fileList, (progress) => {
          this.uploadProgress = progress
        })
        await this.loadFiles()
      } finally {
        this.uploading = false
      }
    },

    async deleteFile(id) {
      await api.deleteFile(id)
      await this.loadFiles()
    },

    async loadSessions() {
      this.sessions = await api.listSessions()
      if (this.current) {
        const fresh = this.sessions.find((session) => session.id === this.current.id)
        if (fresh) this.current = fresh
      }
    },

    async createSession(title) {
      const session = await api.createSession({ title: title || '新会话' })
      this.sessions.unshift(session)
      await this.selectSession(session)
      return session
    },

    async renameSession(id, title) {
      const updated = await api.renameSession(id, title)
      const index = this.sessions.findIndex((session) => session.id === id)
      if (index >= 0) this.sessions[index] = updated
      if (this.current && this.current.id === id) this.current = updated
    },

    async deleteSession(id) {
      await api.deleteSession(id)
      this.sessions = this.sessions.filter((session) => session.id !== id)
      if (this.current && this.current.id === id) {
        this.closeSocket()
        this.current = null
        this.events = []
        this.workspace = []
        this.sqlFlow = { nodes: [], edges: [], files: [], tables: 0, jobs: 0, warnings: [] }
        this.approvals = []
        this.analysisRuns = []
        this.historyRun = null
        this.workflows = []
        this.workflowDetail = null
        if (this.sessions.length) {
          await this.selectSession(this.sessions[0])
        }
      }
    },

    async selectSession(session) {
      this.closeSocket()
      this.current = session
      this.events = []
      this.workspace = []
      this.sqlFlow = { nodes: [], edges: [], files: [], tables: 0, jobs: 0, warnings: [] }
      this.approvals = []
      this.optimistic = []
      this.analysisRuns = []
      this.historyRun = null
      this.workflows = []
      this.workflowDetail = null
      this.running = ['RUNNING'].includes(session.status)
      await this.loadSessionData(session.id)
      await Promise.all([this.refreshSqlFlow(), this.loadAnalysisRuns(), this.loadWorkflows()])
      this.connect(session.id)
    },

    async loadSessionData(sessionId) {
      const [events, workspace, detail] = await Promise.all([
        api.sessionEvents(sessionId),
        api.sessionWorkspace(sessionId),
        api.getSession(sessionId)
      ])
      if (!this.current || this.current.id !== sessionId) return
      this.events = events
      this.workspace = workspace
      this.current = detail.session
      this.running = detail.session.status === 'RUNNING'
      this.approvals = (detail.pendingApprovals || []).map((approval) => ({
        requestId: approval.requestId,
        method: approval.kind,
        payload: JSON.parse(approval.payload || '{}')
      }))
    },

    async refreshWorkspace() {
      if (!this.current || this.historyRun) return
      this.workspace = await api.sessionWorkspace(this.current.id)
      this.refreshSqlFlow()
    },

    async refreshSqlFlow() {
      const empty = { nodes: [], edges: [], files: [], tables: 0, jobs: 0, warnings: [] }
      if (!this.current) {
        this.sqlFlow = empty
        return
      }
      const sessionId = this.current.id
      this.sqlLoading = true
      try {
        const flow = await api.sqlFlow(sessionId)
        if (this.current && this.current.id === sessionId) {
          this.sqlFlow = flow
        }
      } catch (e) {
        if (this.current && this.current.id === sessionId) {
          this.sqlFlow = empty
        }
      } finally {
        this.sqlLoading = false
      }
    },

    async loadAnalysisRuns() {
      if (!this.current) {
        this.analysisRuns = []
        return
      }
      const sessionId = this.current.id
      try {
        const runs = await api.analysisRuns(sessionId)
        if (this.current && this.current.id === sessionId) {
          this.analysisRuns = runs
        }
      } catch (e) {
        if (this.current && this.current.id === sessionId) {
          this.analysisRuns = []
        }
      }
    },

    async loadWorkflows() {
      if (!this.current) {
        this.workflows = []
        this.workflowDetail = null
        return
      }
      const sessionId = this.current.id
      this.workflowLoading = true
      try {
        const workflows = await api.workflows(sessionId)
        if (!this.current || this.current.id !== sessionId) return
        this.workflows = workflows
        if (this.workflowDetail) {
          const stillExists = workflows.some((workflow) => workflow.id === this.workflowDetail.workflow.id)
          if (stillExists) {
            const detail = await api.workflow(this.workflowDetail.workflow.id)
            if (this.current && this.current.id === sessionId) this.workflowDetail = detail
          } else {
            this.workflowDetail = null
          }
        } else if (workflows.length) {
          const detail = await api.workflow(workflows[0].id)
          if (this.current && this.current.id === sessionId) this.workflowDetail = detail
        }
      } finally {
        this.workflowLoading = false
      }
    },

    async selectWorkflow(id) {
      this.workflowDetail = await api.workflow(id)
    },

    async createWorkflow(payload) {
      if (!this.current) return
      const workflow = await api.createWorkflow({ ...payload, sessionId: this.current.id })
      await this.loadWorkflows()
      this.workflowDetail = await api.workflow(workflow.id)
      return workflow
    },

    async runWorkflowStage(stage) {
      if (!this.workflowDetail) return
      const key = globalThis.crypto?.randomUUID?.() || `wf-${Date.now()}-${Math.random()}`
      const run = await api.runWorkflowStage(this.workflowDetail.workflow.id, stage, key)
      await this.loadWorkflows()
      return run
    },

    async decideWorkflowArtifact(artifactId, decision, rationale = '') {
      if (!this.workflowDetail) return
      await api.decideWorkflowArtifact(this.workflowDetail.workflow.id, artifactId, decision, rationale)
      await this.loadWorkflows()
    },

    async reviseWorkflowArtifact(artifactId, content, rationale = '') {
      if (!this.workflowDetail) return
      await api.reviseWorkflowArtifact(this.workflowDetail.workflow.id, artifactId, content, rationale)
      await this.loadWorkflows()
    },

    async selectAnalysisRun(runId) {
      if (!this.current) return
      const sessionId = this.current.id
      const [run, events] = await Promise.all([
        api.analysisRun(sessionId, runId),
        api.sessionEvents(sessionId)
      ])
      if (!this.current || this.current.id !== sessionId) return
      this.historyRun = run
      this.events = events.filter((event) => Number(event.seq) <= Number(run.eventSeq))
      this.workspace = run.workspace || []
      this.sqlFlow = run.sqlFlow || { nodes: [], edges: [], files: [], tables: 0, jobs: 0, warnings: [] }
      this.approvals = []
      this.optimistic = []
      this.running = false
    },

    async exitHistory() {
      if (!this.historyRun) return
      const session = this.current
      this.historyRun = null
      if (session) {
        await this.selectSession(session)
      }
    },

    connect(sessionId) {
      this.closeSocket()
      this.connecting = true
      try {
        socket = new WebSocket(wsUrl())
      } catch (e) {
        this.connecting = false
        return
      }
      socket.onopen = () => {
        this.connecting = false
        this.connected = true
        this.reconnectAttempts = 0
        socket.send(JSON.stringify({ type: 'subscribe', sessionId }))
        heartbeatTimer = setInterval(() => {
          if (socket && socket.readyState === WebSocket.OPEN) {
            socket.send(JSON.stringify({ type: 'ping' }))
          }
        }, 25000)
      }
      socket.onmessage = (message) => {
        try {
          this.handleFrame(JSON.parse(message.data))
        } catch (e) {
          // ignore malformed frames
        }
      }
      socket.onclose = () => {
        this.connected = false
        this.connecting = false
        if (heartbeatTimer) {
          clearInterval(heartbeatTimer)
          heartbeatTimer = null
        }
        if (this.current && this.current.id === sessionId) {
          if (reconnectTimer) clearTimeout(reconnectTimer)
          const delay = Math.min(1000 * 2 ** this.reconnectAttempts, 30000)
          this.reconnectAttempts += 1
          reconnectTimer = setTimeout(() => this.reconnect(sessionId), delay)
        }
      }
    },

    async reconnect(sessionId) {
      try {
        const missing = await api.sessionEvents(sessionId, this.lastSeq)
        for (const event of missing) {
          this.appendEvent(event)
        }
      } catch (e) {
        // keep retrying through the socket reconnect
      }
      if (this.current && this.current.id === sessionId) {
        this.connect(sessionId)
      }
    },

    closeSocket() {
      if (reconnectTimer) {
        clearTimeout(reconnectTimer)
        reconnectTimer = null
      }
      if (heartbeatTimer) {
        clearInterval(heartbeatTimer)
        heartbeatTimer = null
      }
      if (socket) {
        socket.onclose = null
        socket.close()
        socket = null
      }
      this.connected = false
      this.connecting = false
    },

    clearAccountState() {
      this.closeSocket()
      this.$reset()
    },

    handleFrame(frame) {
      if (this.historyRun) return
      if (frame.type === 'workflow.stage') {
        if (this.workflowDetail?.workflow?.id === frame.workflowId) {
          this.selectWorkflow(frame.workflowId).catch(() => {})
        }
        this.loadWorkflows().catch(() => {})
        return
      }
      if (frame.type === 'event' && frame.event) {
        this.appendEvent(frame.event)
        if (['turn/end', 'workspace/changes'].includes(frame.event.type)) {
          this.refreshWorkspace()
        }
        return
      }
      if (frame.type === 'status') {
        this.running = frame.status === 'RUNNING'
        if (this.current) this.current.status = frame.status
        return
      }
      if (frame.type === 'approval') {
        const exists = this.approvals.some((item) => item.requestId === frame.requestId)
        if (!exists) {
          this.approvals.push({
            requestId: frame.requestId,
            method: frame.method,
            payload: frame.payload
          })
        }
        return
      }
      if (frame.type === 'notification' && frame.payload && frame.payload.method === 'subagent.started') {
        return
      }
    },

    appendEvent(event) {
      if (!event) return
      const last = this.events.length ? this.events[this.events.length - 1] : null
      if (last && last.seq >= event.seq) {
        return
      }
      this.events.push(event)
      if (event.type === 'turn/start') {
        this.running = true
      }
      if (event.type === 'turn/end') {
        this.running = false
        if (this.current) this.current.status = 'IDLE'
      }
      if (event.type === 'user/message') {
        const text = (event.data?.message?.content || [])
          .filter((block) => block.type === 'text')
          .map((block) => block.text)
          .join('')
        if (text) {
          this.optimistic = this.optimistic.filter((item) => item.text !== text)
        }
      }
    },

    async send(text) {
      if (!this.current || this.historyRun || !text || !text.trim()) return
      const message = text.trim()
      const optimistic = { id: `opt-${Date.now()}`, text: message, time: Date.now() }
      this.optimistic.push(optimistic)
      try {
        await api.sendMessage(this.current.id, message)
        this.running = true
        if (this.current) this.current.status = 'RUNNING'
        this.loadAnalysisRuns()
      } catch (e) {
        this.optimistic = this.optimistic.filter((item) => item.id !== optimistic.id)
        this.error = e.message
        throw e
      }
    },

    async stop() {
      if (!this.current) return
      await api.stop(this.current.id)
      this.running = false
      if (this.current) this.current.status = 'STOPPED'
    },

    async addFiles(fileIds) {
      if (!this.current || this.historyRun) return
      this.workspace = await api.addFiles(this.current.id, fileIds)
      this.refreshSqlFlow()
    },

    async removeWorkspaceFile(fileId) {
      if (!this.current || this.historyRun) return
      this.workspace = await api.removeFile(this.current.id, fileId)
      this.refreshSqlFlow()
    },

    async decide(requestId, decision) {
      if (!this.current) return
      await api.decide(this.current.id, requestId, decision)
      this.approvals = this.approvals.filter((item) => item.requestId !== requestId)
    },

    clearError() {
      this.error = ''
    }
  }
})
