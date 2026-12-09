import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [vue()],
  server: {
    proxy: {
      '/api': { target: process.env.AUTH_API_PROXY_TARGET || 'http://127.0.0.1:8080', changeOrigin: false },
      '/ws/video': { target: process.env.VISION_PROXY_TARGET || 'ws://127.0.0.1:8000', ws: true },
    },
  },
})
