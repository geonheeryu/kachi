import { expect, test } from '@playwright/test'
import { input } from './input.ts'
import { watchTokens } from './tokens.ts'

// 가입한 브라우저의 쿠키
test.use({ storageState: input('STATE') })

test('등록한 키워드의 요약을 화면에서 읽는다', async ({ page }) => {
  const expectNoTokens = watchTokens(page)
  await page.goto('/')
  await page.getByRole('link', { name: '받은 요약' }).click()

  await page.getByRole('button', { name: `[${input('KEYWORD')}] ${input('SUMMARY_TITLE')}` }).click()
  await expect(page.getByText(input('SUMMARY_CONTENT'))).toBeVisible()

  await expectNoTokens()
})
