<template>
  <div class="app-shell">
    <header class="app-header">
      <div class="header-brand">
        <span class="brand-mark">AI</span>
        <div class="brand-text">
          <strong>大数据测试</strong>
          <small>AI-powered</small>
        </div>
      </div>

      <nav class="top-nav">
        <router-link
          v-for="item in items"
          :key="item.path"
          :to="item.path"
          class="top-nav-item"
          :title="item.label"
        >
          <el-icon class="nav-icon"><component :is="item.icon" /></el-icon>
          <span class="nav-label">{{ item.label }}</span>
        </router-link>
      </nav>

      <div class="header-right">
        <span class="header-user">{{ store.me?.displayName || '未登录' }}</span>
        <el-button v-if="store.me" link class="header-logout" @click="logout">退出登录</el-button>
        <router-link to="/admin" class="header-admin">管理后台</router-link>
      </div>
    </header>

    <main class="shell-main">
      <div v-if="store.authError" class="auth-wall">
        <el-result icon="warning" title="需要登录" :sub-title="store.authError">
          <template #extra>
            <el-button type="primary" @click="goLogin">使用账号登录</el-button>
          </template>
        </el-result>
      </div>
      <router-view v-else />
    </main>
  </div>
</template>

<script setup>
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { Aim, Box, Key, RefreshRight, TrendCharts } from '@element-plus/icons-vue'
import { api } from '../api'
import { usePlatformStore } from '../stores/platform'

const store = usePlatformStore()
const router = useRouter()

const items = [
  { path: '/credentials', label: '凭证配置', icon: Key },
  { path: '/test', label: '智能测试', icon: Aim },
  { path: '/regression', label: '回归测试', icon: RefreshRight },
  { path: '/sandbox', label: '沙箱执行', icon: Box },
  { path: '/operations', label: '运营统计', icon: TrendCharts }
]

onMounted(async () => {
  if (!store.ready || !store.me) await store.bootstrap()
  if (store.me?.mustChangePassword) {
    router.replace('/login?force=1')
  }
})

function goLogin() {
  router.push({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
}

async function logout() {
  try {
    await api.logout()
  } catch {
    // Always leave the authenticated shell even when the session has expired.
  }
  store.clearAccountState()
  router.replace('/login')
}
</script>

<style scoped>
.app-shell {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--bg);
}

.app-header {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 0 0 52px;
  height: 52px;
  padding: 0 14px;
  border-bottom: 1px solid var(--border-soft);
  background: rgba(255, 255, 255, 0.82);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  z-index: 10;
}

.header-brand {
  display: flex;
  align-items: center;
  gap: 9px;
  flex: 0 0 auto;
  padding-right: 6px;
}

.header-brand .brand-text strong {
  font-family: var(--font-display);
  font-size: 14px;
  font-weight: 600;
  letter-spacing: -0.2px;
  white-space: nowrap;
}

.header-brand .brand-text small {
  color: var(--accent);
  font-size: 9px;
  font-weight: 600;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  white-space: nowrap;
}

.top-nav {
  display: flex;
  align-items: center;
  gap: 4px;
  flex: 1;
  min-width: 0;
  height: 100%;
  margin-left: 6px;
  padding: 0 10px;
  border-left: 1px solid var(--border-soft);
  overflow-x: auto;
  scrollbar-width: none;
}

.top-nav::-webkit-scrollbar {
  display: none;
}

.top-nav-item {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 auto;
  width: 38px;
  height: 34px;
  padding: 0;
  border-radius: 8px;
  color: var(--text-dim);
  text-decoration: none;
  white-space: nowrap;
  overflow: hidden;
  transition: width 0.18s ease, background 0.15s ease, color 0.15s ease;
}

.top-nav-item:hover {
  justify-content: flex-start;
  width: 124px;
  padding: 0 11px;
  background: var(--panel-2);
  color: var(--heading);
}

.top-nav-item.router-link-active {
  justify-content: flex-start;
  width: 124px;
  padding: 0 11px;
  background: rgba(99, 91, 255, 0.1);
  color: var(--accent-strong);
  box-shadow: inset 0 0 0 1px rgba(99, 91, 255, 0.08);
}

.top-nav-item.router-link-active .nav-label {
  max-width: 92px;
  margin-left: 8px;
  opacity: 1;
}

.top-nav-item.router-link-active:hover {
  background: var(--accent-soft);
  color: var(--accent-strong);
}

.nav-icon {
  flex: 0 0 auto;
  font-size: 16px;
}

.nav-label {
  max-width: 0;
  margin-left: 0;
  overflow: hidden;
  opacity: 0;
  font-size: 12.5px;
  transition: max-width 0.18s ease, opacity 0.15s ease, margin-left 0.18s ease;
}

.top-nav-item:hover .nav-label {
  max-width: 92px;
  margin-left: 8px;
  opacity: 1;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
  flex: 0 0 auto;
  padding-left: 8px;
  border-left: 1px solid var(--border-soft);
}

.header-user {
  color: #6b7c93;
  font-size: 12px;
  white-space: nowrap;
}

.header-logout {
  padding: 0;
  color: var(--text-dim);
  font-size: 11px;
}

.header-logout:hover {
  color: var(--accent-strong);
}

.header-admin {
  padding: 5px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 1px 2px rgba(10, 37, 64, 0.04);
  color: var(--text-dim);
  font-size: 11.5px;
  font-weight: 500;
  text-decoration: none;
  white-space: nowrap;
  transition: border-color 0.2s ease, color 0.2s ease, box-shadow 0.2s ease;
}

.header-admin:hover {
  border-color: #cfd8e3;
  color: var(--accent-strong);
  box-shadow: 0 2px 4px rgba(10, 37, 64, 0.06);
}

.shell-main {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

.auth-wall {
  display: grid;
  height: 100%;
  place-items: center;
  padding: 24px;
}

.auth-wall .hint {
  color: var(--text-dim);
  font-size: 12px;
}

@media (max-width: 900px) {
  .header-brand .brand-text {
    display: none;
  }

  .header-user {
    display: none;
  }

  .top-nav {
    padding: 0 4px;
  }
}
</style>
