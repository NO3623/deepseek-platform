<template>
  <main class="login-page">
    <section class="login-card">
      <div class="brand-mark">AI</div>
      <span class="eyebrow">DSH PLATFORM</span>
      <h1>{{ changingPassword ? '设置新密码' : '账号登录' }}</h1>
      <p v-if="changingPassword" class="login-intro">
        {{ user?.displayName }}，这是首次登录，请先设置个人密码。
      </p>
      <p v-else class="login-intro">使用管理员分配的用户名和密码登录。</p>

      <el-alert
        v-if="legacyLink"
        class="login-alert"
        type="info"
        :closable="false"
        title="访问链接登录已停用，请使用账号和密码。"
      />

      <el-form v-if="!changingPassword" label-position="top" @submit.prevent="submitLogin">
        <el-form-item label="用户名">
          <el-input
            v-model="form.username"
            autocomplete="username"
            placeholder="输入用户名"
            @keyup.enter="submitLogin"
          />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            autocomplete="current-password"
            placeholder="输入密码"
            @keyup.enter="submitLogin"
          />
        </el-form-item>
        <el-button class="submit-button" type="primary" :loading="loading" @click="submitLogin">
          登录
        </el-button>
      </el-form>

      <el-form v-else label-position="top" @submit.prevent="submitPasswordChange">
        <el-form-item label="当前临时密码">
          <el-input
            v-model="currentPassword"
            type="password"
            show-password
            autocomplete="current-password"
            placeholder="输入管理员提供的临时密码"
          />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input
            v-model="newPassword"
            type="password"
            show-password
            autocomplete="new-password"
            placeholder="至少 12 个字符"
          />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input
            v-model="confirmPassword"
            type="password"
            show-password
            autocomplete="new-password"
            placeholder="再次输入新密码"
            @keyup.enter="submitPasswordChange"
          />
        </el-form-item>
        <el-button class="submit-button" type="primary" :loading="loading" @click="submitPasswordChange">
          保存并进入平台
        </el-button>
      </el-form>

      <p class="login-footnote">账号由平台管理员创建。如需重置密码，请联系管理员。</p>
    </section>
  </main>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { usePlatformStore } from '../stores/platform'

const route = useRoute()
const router = useRouter()
const platform = usePlatformStore()
const form = reactive({ username: '', password: '' })
const loading = ref(false)
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const user = ref(null)
const changingPassword = computed(() => Boolean(user.value?.mustChangePassword))
const legacyLink = computed(() => route.query.legacyLink === 'disabled')

onMounted(async () => {
  try {
    const result = await api.me()
    user.value = result.user
    platform.me = result.user
    platform.authError = ''
    if (!user.value.mustChangePassword) {
      await platform.bootstrap()
      await goToApp()
    }
  } catch {
    // Unauthenticated users stay on the login form.
  }
})

async function submitLogin() {
  if (loading.value) return
  if (!form.username.trim() || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const result = await api.login({
      username: form.username.trim(),
      password: form.password
    })
    user.value = result.user
    platform.me = result.user
    platform.authError = ''
    platform.ready = true
    if (result.mustChangePassword) {
      currentPassword.value = form.password
      form.password = ''
      ElMessage.info('首次登录，请先设置新密码')
    } else {
      await platform.bootstrap()
      await goToApp()
    }
  } catch (e) {
    ElMessage.error(e.message || '登录失败')
  } finally {
    loading.value = false
  }
}

async function submitPasswordChange() {
  if (loading.value) return
  if (!currentPassword.value) {
    ElMessage.warning('请输入当前临时密码')
    return
  }
  if (newPassword.value.length < 12) {
    ElMessage.warning('新密码至少需要 12 个字符')
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  loading.value = true
  try {
    const updated = await api.changePassword({
      currentPassword: currentPassword.value,
      newPassword: newPassword.value
    })
    user.value = updated
    platform.me = updated
    platform.authError = ''
    currentPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
    ElMessage.success('密码已更新')
    await platform.bootstrap()
    await goToApp()
  } catch (e) {
    ElMessage.error(e.message || '更新密码失败')
  } finally {
    loading.value = false
  }
}

async function goToApp() {
  const target = typeof route.query.redirect === 'string'
    && route.query.redirect.startsWith('/')
    && !route.query.redirect.startsWith('//')
    ? route.query.redirect
    : '/test'
  await router.replace(target)
}
</script>

<style scoped>
.login-page {
  display: grid;
  min-height: 100vh;
  place-items: center;
  padding: 24px;
  background:
    radial-gradient(circle at 18% 12%, rgba(99, 91, 255, 0.09), transparent 30%),
    var(--bg);
}

.login-card {
  width: min(420px, 100%);
  padding: 30px;
  border: 1px solid var(--border);
  border-radius: 14px;
  background: var(--panel);
  box-shadow: var(--shadow-card);
}

.brand-mark {
  display: grid;
  width: 38px;
  height: 38px;
  margin-bottom: 22px;
  place-items: center;
  border-radius: 11px;
  background: linear-gradient(135deg, #635bff, #817bff);
  color: #fff;
  font-size: 13px;
  font-weight: 700;
}

.eyebrow {
  color: var(--accent-strong);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.1em;
}

h1 {
  margin: 7px 0 5px;
  color: var(--heading);
  font-size: 23px;
}

.login-intro,
.login-footnote {
  color: var(--text-dim);
  font-size: 12px;
  line-height: 1.55;
}

.login-intro {
  margin: 0 0 22px;
}

.login-alert {
  margin: -8px 0 16px;
}

.submit-button {
  width: 100%;
  margin-top: 4px;
}

.login-footnote {
  margin: 18px 0 0;
  font-size: 10.5px;
}
</style>
