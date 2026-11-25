const jsonHeaders = { 'Content-Type': 'application/json' }

export class ApiError extends Error {
  constructor(status, message, code) {
    super(message)
    this.status = status
    this.code = code
  }
}

async function request(path, options = {}) {
  const response = await fetch(path, { credentials: 'include', ...options })
  if (response.status === 401) {
    throw new ApiError(401, '登录状态已失效，请使用账号重新登录', 'unauthorized')
  }
  if (!response.ok) {
    let payload = {}
    try {
      payload = await response.json()
    } catch (e) {
      payload = {}
    }
    throw new ApiError(response.status, payload.message || `请求失败 (${response.status})`, payload.error)
  }
  if (response.status === 204) {
    return null
  }
  const type = response.headers.get('content-type') || ''
  if (type.includes('application/json')) {
    return response.json()
  }
  return response.text()
}

function adminHeaders(adminToken, extra = {}) {
  return { ...extra, 'X-Admin-Token': adminToken || '' }
}

export const api = {
  me: () => request('/api/me'),
  login: (payload) =>
    request('/api/auth/login', { method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload) }),
  changePassword: (payload) =>
    request('/api/auth/change-password', { method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload) }),
  logout: () => request('/api/auth/logout', { method: 'POST' }),

  listFiles: (keyword) => request(`/api/files${keyword ? `?keyword=${encodeURIComponent(keyword)}` : ''}`),
  uploadFiles: (files, onProgress) => uploadWithProgress('/api/files', files, onProgress),
  deleteFile: (id) => request(`/api/files/${id}`, { method: 'DELETE' }),
  fileContentUrl: (id) => `/api/files/${id}/content`,

  listSessions: () => request('/api/sessions'),
  createSession: (payload) => request('/api/sessions', { method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload) }),
  getSession: (id) => request(`/api/sessions/${id}`),
  renameSession: (id, title) => request(`/api/sessions/${id}`, { method: 'PATCH', headers: jsonHeaders, body: JSON.stringify({ title }) }),
  deleteSession: (id) => request(`/api/sessions/${id}`, { method: 'DELETE' }),
  sessionEvents: (id, afterSeq = 0) => request(`/api/sessions/${id}/events?afterSeq=${afterSeq}`),
  sessionWorkspace: (id) => request(`/api/sessions/${id}/workspace`),
  sqlFlow: (id) => request(`/api/sessions/${id}/sql-flow`),
  analysisRuns: (id) => request(`/api/sessions/${id}/analysis-runs`),
  analysisRun: (id, runId) => request(`/api/sessions/${id}/analysis-runs/${runId}`),
  addFiles: (id, fileIds) => request(`/api/sessions/${id}/files`, { method: 'POST', headers: jsonHeaders, body: JSON.stringify({ fileIds }) }),
  removeFile: (id, fileId) => request(`/api/sessions/${id}/files/${fileId}`, { method: 'DELETE' }),
  sendMessage: (id, text) => request(`/api/sessions/${id}/messages`, { method: 'POST', headers: jsonHeaders, body: JSON.stringify({ text }) }),
  stop: (id) => request(`/api/sessions/${id}/stop`, { method: 'POST' }),
  decide: (id, requestId, decision) =>
    request(`/api/sessions/${id}/approvals/${requestId}`, { method: 'POST', headers: jsonHeaders, body: JSON.stringify(decision) }),

  workflows: (sessionId) => request(`/api/workflows?sessionId=${encodeURIComponent(sessionId)}`),
  workflow: (id) => request(`/api/workflows/${id}`),
  createWorkflow: (payload) =>
    request('/api/workflows', { method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload) }),
  runWorkflowStage: (id, stage, idempotencyKey) =>
    request(`/api/workflows/${id}/stages/${stage}/run`, {
      method: 'POST',
      headers: { ...jsonHeaders, 'Idempotency-Key': idempotencyKey },
      body: '{}'
    }),
  decideWorkflowArtifact: (id, artifactId, decision, rationale = '') =>
    request(`/api/workflows/${id}/artifacts/${artifactId}/${decision}`, {
      method: 'POST',
      headers: jsonHeaders,
      body: JSON.stringify({ rationale })
    }),
  reviseWorkflowArtifact: (id, artifactId, content, rationale = '') =>
    request(`/api/workflows/${id}/artifacts/${artifactId}/revise`, {
      method: 'POST',
      headers: jsonHeaders,
      body: JSON.stringify({ content, rationale })
    }),

  llmCredential: () => request('/api/credentials/llm'),
  saveLlmCredential: (payload) =>
    request('/api/credentials/llm', { method: 'PUT', headers: jsonHeaders, body: JSON.stringify(payload) }),
  deleteLlmCredential: () => request('/api/credentials/llm', { method: 'DELETE' }),
  sshKeys: () => request('/api/credentials/ssh-keys'),
  addSshKey: (payload) =>
    request('/api/credentials/ssh-keys', { method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload) }),
  deleteSshKey: (id) => request(`/api/credentials/ssh-keys/${id}`, { method: 'DELETE' }),

  archives: ({ workflowId, q, page, size } = {}) => {
    const params = new URLSearchParams()
    if (workflowId) params.set('workflowId', workflowId)
    if (q) params.set('q', q)
    if (page != null) params.set('page', page)
    if (size != null) params.set('size', size)
    const qs = params.toString()
    return request(`/api/archives${qs ? `?${qs}` : ''}`)
  },
  archive: (id) => request(`/api/archives/${id}`),
  createArchive: (payload) =>
    request('/api/archives', { method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload) }),
  deleteArchive: (id) => request(`/api/archives/${id}`, { method: 'DELETE' }),

  regressionPlans: () => request('/api/regression/plans'),
  createRegressionPlan: (payload) =>
    request('/api/regression/plans', { method: 'POST', headers: jsonHeaders, body: JSON.stringify(payload) }),
  updateRegressionPlan: (id, payload) =>
    request(`/api/regression/plans/${id}`, { method: 'PATCH', headers: jsonHeaders, body: JSON.stringify(payload) }),
  deleteRegressionPlan: (id) => request(`/api/regression/plans/${id}`, { method: 'DELETE' }),
  runRegressionPlan: (id) => request(`/api/regression/plans/${id}/run`, { method: 'POST' }),
  regressionPlanRuns: (id) => request(`/api/regression/plans/${id}/runs`),
  regressionRuns: (limit = 50) => request(`/api/regression/runs?limit=${limit}`),
  regressionRun: (id) => request(`/api/regression/runs/${id}`),

  adminUsers: (token) => request('/api/admin/users', { headers: adminHeaders(token) }),
  adminUserUsage: (token, userId, days = 30) =>
    request(`/api/admin/users/${userId}/usage?days=${days}`, { headers: adminHeaders(token) }),
  adminCreateUser: (token, payload) =>
    request('/api/admin/users', { method: 'POST', headers: adminHeaders(token, jsonHeaders), body: JSON.stringify(payload) }),
  adminResetCredentials: (token, userId, payload) =>
    request(`/api/admin/users/${userId}/credentials`, {
      method: 'PUT', headers: adminHeaders(token, jsonHeaders), body: JSON.stringify(payload)
    }),
  adminSetUserStatus: (token, userId, status) =>
    request(`/api/admin/users/${userId}/status`, {
      method: 'PATCH', headers: adminHeaders(token, jsonHeaders), body: JSON.stringify({ status })
    }),
  adminSessions: (token) => request('/api/admin/sessions', { headers: adminHeaders(token) }),
  adminAudit: (token) => request('/api/admin/audit', { headers: adminHeaders(token) }),
  adminStats: (token) => request('/api/admin/stats', { headers: adminHeaders(token) }),
  adminLlmStatus: (token) => request('/api/admin/llm', { headers: adminHeaders(token) }),
  adminUpdateLlm: (token, payload) =>
    request('/api/admin/llm', { method: 'POST', headers: adminHeaders(token, jsonHeaders), body: JSON.stringify(payload) })
}

function uploadWithProgress(path, files, onProgress) {
  return new Promise((resolve, reject) => {
    const form = new FormData()
    for (const file of files) {
      form.append('file', file)
    }
    const xhr = new XMLHttpRequest()
    xhr.open('POST', path)
    xhr.withCredentials = true
    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable && onProgress) {
        onProgress(Math.round((event.loaded / event.total) * 100))
      }
    }
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) {
        try {
          resolve(JSON.parse(xhr.responseText))
        } catch (e) {
          resolve(null)
        }
      } else {
        let message = `上传失败 (${xhr.status})`
        try {
          message = JSON.parse(xhr.responseText).message || message
        } catch (e) {
          // ignore
        }
        reject(new ApiError(xhr.status, message, 'upload_failed'))
      }
    }
    xhr.onerror = () => reject(new ApiError(0, '上传失败，请检查网络', 'network'))
    xhr.send(form)
  })
}
