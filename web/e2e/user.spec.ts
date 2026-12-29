import { expect, type Page, test } from '@playwright/test'

test('로그인하지 않으면 로그인 화면으로 보낸다', async ({ page }) => {
  await page.goto('/me')

  await expect(page).toHaveURL('/login')
  await expect(page.getByRole('alert')).toHaveCount(0)
})

test('로그인에 실패한 까닭을 보여 준다', async ({ page }) => {
  // 로그인에 실패했을 때 user-service가 주소에 붙여 보내는 사유
  const messages = {
    cancelled: '취소했습니다',
    email_in_use: '처음 가입한 방법',
    email_unverified: '이메일을 확인할 수 없는',
    login_failed: '다시 시도해 주세요',
    // 객체의 기본 속성과 이름이 같은 값
    constructor: '다시 시도해 주세요',
  }
  for (const [reason, message] of Object.entries(messages)) {
    await page.goto(`/login?error=${reason}`)
    await expect(page.getByRole('alert')).toContainText(message)
  }
})

test('화면 크기가 휴대폰이어도 가로로 넘치지 않는다', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await login(page)

  await expectNoOverflow(page)
})

test('다시 조회하다가 실패해도 보던 화면을 유지한다', async ({ page }) => {
  await page.clock.install()
  await login(page)

  const failed = await failRefetch(page, '/api/v1/me')

  expect(failed).toBeGreaterThan(1)
  await expect(page.getByRole('heading', { name: '내 정보' })).toBeVisible()
  await expect(page.getByRole('alert')).toHaveCount(0)
})

test('쓰던 중에 세션이 끝나면 로그인 화면에서 알린다', async ({ page, context }) => {
  // 화면의 첫 조회가 끝난 뒤의 세션 만료 (login이 내 정보의 제목까지 확인)
  await login(page)
  await context.clearCookies()

  await page.getByRole('button', { name: '로그아웃' }).click()

  await expect(page).toHaveURL('/login?error=session_expired')
  await expect(page.getByRole('alert')).toContainText('다시 로그인해 주세요')
})

test('로그아웃하면 뒤로 가도 화면이 보이지 않는다', async ({ page }) => {
  await login(page)
  await expect(page.getByText('user@google.example')).toBeVisible()

  await page.getByRole('button', { name: '로그아웃' }).click()
  await expect(page).toHaveURL('/login')
  await page.goBack()

  await expect(page).toHaveURL('/login')
})

async function login(page: Page): Promise<void> {
  await page.goto('/login')
  await page.getByRole('link', { name: 'Google로 계속하기' }).click()
  await expect(page.getByRole('heading', { name: '내 정보' })).toBeVisible()
}

async function expectNoOverflow(page: Page): Promise<void> {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
}

/** 다른 창에 갔다가 돌아와 시작된 조회를 재시도까지 모두 실패하게 하고 실패한 횟수를 돌려주는 함수. */
async function failRefetch(page: Page, path: string): Promise<number> {
  let failed = 0
  await page.route(`**${path}`, async (route) => {
    await route.fulfill({ status: 503 })
    failed++
  })
  await page.clock.fastForward('01:00')
  await page.evaluate(() => window.dispatchEvent(new Event('visibilitychange')))
  await expect(async () => {
    await page.clock.runFor(1_000)
    expect(failed).toBe(3)
  }).toPass()
  // 마지막 실패를 화면이 그릴 시간
  await page.clock.runFor(1_000)
  await page.unroute(`**${path}`)
  return failed
}
