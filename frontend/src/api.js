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
    throw new ApiError(401, '访问令牌无效或已失效，请使用管理员提供的专属链接进入', 'unauthorized')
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

  adminUsers: (token) => request('/api/admin/users', { headers: adminHeaders(token) }),
  adminCreateUser: (token, payload) =>
    request('/api/admin/users', { method: 'POST', headers: adminHeaders(token, jsonHeaders), body: JSON.stringify(payload) }),
  adminTokens: (token, userId) => request(`/api/admin/users/${userId}/tokens`, { headers: adminHeaders(token) }),
  adminIssueToken: (token, userId, label) =>
    request(`/api/admin/users/${userId}/tokens`, { method: 'POST', headers: adminHeaders(token, jsonHeaders), body: JSON.stringify({ label }) }),
  adminRevokeToken: (token, tokenId) =>
    request(`/api/admin/tokens/${tokenId}/revoke`, { method: 'POST', headers: adminHeaders(token) }),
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
