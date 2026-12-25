import { defineConfig, devices } from '@playwright/test'

const PORT = 4173

/** Checks what jsdom can't: contrast, layout and the real focus (NFR-07). The tests stand in for the API. */
export default defineConfig({
  testDir: 'browser',
  fullyParallel: true,
  forbidOnly: true,
  reporter: 'list',
  use: {
    baseURL: `http://127.0.0.1:${PORT}`,
    // Not the zone of any stop, so a mix-up of the two makes a test fail.
    timezoneId: 'Asia/Tokyo',
    locale: 'en-US',
  },
  projects: [
    { name: 'phone', use: { ...devices['Desktop Chrome'], viewport: { width: 360, height: 740 }, hasTouch: true } },
    { name: 'desktop', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 800 } } },
  ],
  webServer: {
    // The built client, as it is shipped.
    command: `npm run build && npx vite preview --host 127.0.0.1 --port ${PORT} --strictPort`,
    port: PORT,
  },
})
