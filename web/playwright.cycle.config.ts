import { defineConfig } from '@playwright/test'
import { input } from './cycle/input.ts'

// `:e2e-test:e2eTest`가 띄운 서비스에 접속하는 시험. 단계마다 파일 하나를 골라 부른다.
export default defineConfig({
  testDir: 'cycle',
  outputDir: input('RESULTS'),
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: 'list',
  use: {
    baseURL: input('URL'),
    channel: 'chrome',
    locale: 'ko-KR',
    timezoneId: 'Asia/Seoul',
    trace: 'retain-on-failure',
  },
})
