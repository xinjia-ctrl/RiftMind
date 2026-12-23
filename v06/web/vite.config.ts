import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
export default defineConfig({
  plugins: [vue()],
  base: './',
  server: { host: '127.0.0.1', fs: { allow: ['../..'] }, proxy: { '/api': 'http://127.0.0.1:8096' } },
  build: { modulePreload: false, rollupOptions: { output: { inlineDynamicImports: true } } },
})
