import { defineConfig } from '@playwright/test'

const PORT = 5174

export default defineConfig({
  testDir: 'e2e',
  forbidOnly: Boolean(process.env.CI),
  timeout: 15_000,
  fullyParallel: true,
  reporter: 'list',
  use: {
    baseURL: `http://localhost:${PORT}`,
    // 브라우저를 내려받지 않고 설치된 Chrome을 쓴다.
    channel: 'chrome',
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    trace: 'retain-on-failure',
  },
  webServer: {
    command: `npm run dev -- --port ${PORT}`,
    url: `http://localhost:${PORT}`,
    reuseExistingServer: false,
  },
})
