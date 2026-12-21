import { fileURLToPath, URL } from 'node:url'

import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { createDeviceSimulatorPlugin } from './deviceSimulatorPlugin.ts'

const deviceSimulatorEnvironment = loadEnv('development', process.cwd(), '')

export default defineConfig({
  plugins: [vue(), createDeviceSimulatorPlugin(deviceSimulatorEnvironment)],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    host: '127.0.0.1',
    port: 5173,
    proxy: {
      '/api/device': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
      },
      '/api': {
        target: 'http://127.0.0.1:8081',
        changeOrigin: true,
      },
    },
  },
})
