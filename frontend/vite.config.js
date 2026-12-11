import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'
import { viteStaticCopy } from 'vite-plugin-static-copy'

export default defineConfig({
  plugins: [vue(), viteStaticCopy({
    targets: [
      { src: 'node_modules/tesseract.js/dist/worker.min.js', dest: 'preparation-assets/ocr', rename: { stripBase: true } },
      { src: 'node_modules/tesseract.js-core/*lstm.wasm.js', dest: 'preparation-assets/ocr', rename: { stripBase: true } },
      { src: 'node_modules/@tesseract.js-data/{eng,kor}/4.0.0_best_int/*.traineddata.gz', dest: 'preparation-assets/ocr', rename: { stripBase: true } },
      ...['cmaps', 'standard_fonts', 'wasm', 'iccs'].map(dir => ({
        src: 'node_modules/pdfjs-dist/' + dir + '/*',
        dest: 'preparation-assets/pdf/' + dir,
        rename: { stripBase: true },
      })),
    ],
  })],
  server: {
    proxy: {
      '/api': { target: process.env.AUTH_API_PROXY_TARGET || 'http://127.0.0.1:8080', changeOrigin: false },
      '/ws/video': { target: process.env.VISION_PROXY_TARGET || 'ws://127.0.0.1:8000', ws: true },
    },
  },
})
