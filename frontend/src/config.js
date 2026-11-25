export const APP_NAME = import.meta.env.VITE_APP_NAME || '大数据测试（AI-powered）'

/**
 * Top-bar application catalogue. Replace/extend these entries when the real
 * application, repository, branch and environment registry is available.
 */
export const APPLICATIONS = [
  {
    id: 'F-AMA',
    repos: [
      { id: 'f-ama-service', branches: ['main', 'develop', 'release/2026.11', 'feature/ama-perf'] },
      { id: 'f-ama-web', branches: ['main', 'develop', 'feature/ama-ui'] }
    ],
    environments: ['SIT-1', 'SIT-2', 'UAT']
  },
  {
    id: 'F-CACA',
    repos: [
      { id: 'f-caca-service', branches: ['main', 'develop', 'release/2026.10'] },
      { id: 'f-caca-batch', branches: ['main', 'develop', 'feature/caca-etl'] }
    ],
    environments: ['SIT-1', 'SIT-3', 'UAT']
  },
  {
    id: 'F-CMB',
    repos: [
      { id: 'f-cmb-service', branches: ['main', 'develop', 'release/2026.09'] },
      { id: 'f-cmb-web', branches: ['main', 'develop', 'feature/cmb-ui'] }
    ],
    environments: ['SIT-2', 'UAT']
  }
]
