import { once } from 'node:events'
import { type AddressInfo, createServer } from 'node:net'
import { defineConfig } from '@playwright/test'

// 다른 작업 폴더의 시험과 겹치지 않는 포트. worker process는 환경변수로 같은 값을 받는다.
const PORT = (process.env.KACHI_WEB_TEST_PORT ??= await freePort())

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
    command: `npm run dev:fake -- --port ${PORT}`,
    url: `http://localhost:${PORT}`,
    reuseExistingServer: false,
  },
})

async function freePort(): Promise<string> {
  const server = createServer().listen(0)
  await once(server, 'listening')
  const { port } = server.address() as AddressInfo
  server.close()
  await once(server, 'close')
  return String(port)
}
