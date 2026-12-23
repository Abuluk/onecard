import { loadEnv, mergeConfig } from 'vite'

import viteConfig from './vite.config.ts'

const environment = loadEnv('standalone', process.cwd(), '')
const defaultApiTarget = environment.VITE_API_PROXY_TARGET || 'http://127.0.0.1:8081'

export default mergeConfig(viteConfig, {
  build: {
    outDir: 'dist-standalone',
    emptyOutDir: true,
  },
  server: {
    proxy: {
      '/api/device': {
        target: environment.VITE_DEVICE_API_PROXY_TARGET || defaultApiTarget,
        changeOrigin: true,
      },
      '/api': {
        target: environment.VITE_ACCESS_API_PROXY_TARGET || defaultApiTarget,
        changeOrigin: true,
      },
    },
  },
})
