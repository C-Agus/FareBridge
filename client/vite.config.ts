import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react()],
  // Same paths as nginx.conf.template, so the client always calls /api on its own origin (no CORS).
  server: { proxy: { '/api': 'http://localhost:8080' } },
  // The tests in browser/ need a real browser and run with Playwright.
  test: { environment: 'jsdom', include: ['src/**/*.test.{ts,tsx}'] },
})
