import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig(({ mode }) => {
  const gateway = loadEnv(mode, '.', 'GATEWAY_').GATEWAY_URL ?? 'http://localhost:8080'
  return {
    plugins: [react()],
    server: {
      port: 5173,
      proxy: {
        '/api': gateway,
        '/ws': { target: gateway.replace(/^http/, 'ws'), ws: true },
      },
    },
  }
})
