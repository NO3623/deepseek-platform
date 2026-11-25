import { createRouter, createWebHistory } from 'vue-router'
import AppShell from './components/AppShell.vue'
import WorkspaceView from './views/WorkspaceView.vue'
import CredentialsView from './views/CredentialsView.vue'
import RegressionView from './views/RegressionView.vue'
import SandboxView from './views/SandboxView.vue'
import OperationsView from './views/OperationsView.vue'
import AdminView from './views/AdminView.vue'
import LoginView from './views/LoginView.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: LoginView },
    {
      path: '/',
      component: AppShell,
      children: [
        { path: '', redirect: '/test' },
        { path: 'test', name: 'test', component: WorkspaceView },
        { path: 'credentials', name: 'credentials', component: CredentialsView },
        { path: 'regression', name: 'regression', component: RegressionView },
        { path: 'sandbox', name: 'sandbox', component: SandboxView },
        { path: 'operations', name: 'operations', component: OperationsView }
      ]
    },
    { path: '/admin', name: 'admin', component: AdminView }
  ]
})

export default router
