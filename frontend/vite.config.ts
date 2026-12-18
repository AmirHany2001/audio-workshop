import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// In development the page is served by Vite on :5173 and the API runs on :8080. The proxy makes the browser see ONE
// site, exactly like the Vercel rewrite does in production, so the refresh cookie behaves the same way.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: { '/api': { target: 'http://localhost:8080', changeOrigin: false } },
  },
  test: {
    environment: 'jsdom',
    environmentOptions: { jsdom: { url: 'http://localhost/' } }, // so relative addresses (XHR) match the mock server
    setupFiles: ['./src/test/setup.ts'],
    globals: false,
    css: false,
  },
})
