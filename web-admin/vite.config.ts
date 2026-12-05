import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  build: {
    chunkSizeWarningLimit: 1600
  },
  server: {
    port: 5173,
    proxy: {
      // 开发代理默认指向 Docker 后端(18080)；本机 IDE 直跑后端(8080)时设环境变量 VITE_PROXY_TARGET 覆盖
      '/api': process.env.VITE_PROXY_TARGET || 'http://localhost:18080',
      '/uploads': process.env.VITE_PROXY_TARGET || 'http://localhost:18080'
    }
  }
})
