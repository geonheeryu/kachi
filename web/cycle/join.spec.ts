import { expect, test } from '@playwright/test'
import { input } from './input.ts'
import { watchTokens } from './tokens.ts'

test('Google 계정으로 가입해 채널을 연결하고 키워드를 등록한다', async ({ page, context }) => {
  const tokens = watchTokens(page)
  await page.goto('/')
  const google = page.getByRole('link', { name: 'Google로 계속하기' })
  await expect(google).toBeVisible()
  await tokens.readAll()
  await google.click()
  const account = page.getByRole('link', { name: input('EMAIL') })
  await expect(account).toBeVisible()
  await tokens.readAll()
  await account.click()

  await page.getByRole('link', { name: '채널 연결하기' }).click()
  const slack = page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: 'Slack' }) })
  await slack.getByLabel('Slack webhook 주소').fill(input('WEBHOOK_URL'))
  await slack.getByRole('button', { name: '연결' }).click()
  await expect(slack.getByText('연결됨')).toBeVisible()

  await page.getByRole('link', { name: '키워드', exact: true }).click()
  await page.getByLabel('새 키워드').fill(input('KEYWORD'))
  await page.getByRole('button', { name: '등록' }).click()
  await expect(page.getByRole('heading', { name: input('KEYWORD') })).toBeVisible()

  await tokens.expectNone()
  await context.storageState({ path: input('STATE') })
})
