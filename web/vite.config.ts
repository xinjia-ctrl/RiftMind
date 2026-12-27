import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
export default defineConfig({
  plugins: [vue()],
  // Every component uses <script setup>. Keep the offline bundle free of the legacy runtime.
  define: { __VUE_OPTIONS_API__: false },
  base: './',
  server: { host: '127.0.0.1', fs: { allow: ['..'] }, proxy: { '/api': 'http://127.0.0.1:8098' } },
  build: { modulePreload: false, rollupOptions: { output: { inlineDynamicImports: true } } },
})
