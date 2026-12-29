import { expect, test } from '@playwright/test'

test('없는 주소로 들어오면 알린다', async ({ page }) => {
  await page.goto('/nowhere')

  await expect(page.getByRole('heading', { name: '없는 페이지입니다' })).toBeVisible()
})
