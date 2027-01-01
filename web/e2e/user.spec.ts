import { expect, type Page, test } from '@playwright/test'

const SLACK_URL = 'https://hooks.slack.com/services/T000/B000/abcd1234'
const DISCORD_URL = 'https://discord.com/api/webhooks/1/efgh5678'

test('로그인하지 않으면 로그인 화면으로 보낸다', async ({ page }) => {
  await page.goto('/channels')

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

test('채널을 연결하고 주소를 바꾸고 끊는다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await expect(page.getByText('https://hooks.slack.com/****')).toBeVisible()
  await expect(page.getByText(SLACK_URL)).toHaveCount(0)

  await card(page, 'Slack').getByRole('button', { name: '주소 바꾸기' }).click()
  await expect(page.getByRole('status')).toHaveCount(0)
  await page.getByLabel('Slack webhook 주소').fill(`${SLACK_URL}zz99`)
  await card(page, 'Slack').getByRole('button', { name: '바꾸기', exact: true }).click()
  await expect(card(page, 'Slack').getByRole('status')).toContainText('저장했습니다')

  await disconnect(page, 'Slack')
})

test('연결을 끊다가 실패하면 알리고 확인을 다시 열면 지난 실패를 지운다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await page.route('**/api/v1/me/channel-bindings/**', (route) => route.fulfill({ status: 502 }))
  const slack = card(page, 'Slack')

  await slack.getByRole('button', { name: '연결 끊기' }).click()
  await slack.getByRole('button', { name: '끊기', exact: true }).click()
  await expect(slack.getByRole('alert')).toContainText('다시 시도해 주세요')
  await slack.getByRole('button', { name: '취소' }).click()
  await slack.getByRole('button', { name: '연결 끊기' }).click()

  await expect(slack.getByRole('button', { name: '끊기', exact: true })).toBeVisible()
  await expect(slack.getByRole('alert')).toHaveCount(0)
})

test('요청이 끝날 때까지 채널 카드의 다른 조작을 막는다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  const answer = await holdRequests(page, '**/api/v1/me/channel-bindings/**')
  const slack = card(page, 'Slack')

  await slack.getByRole('button', { name: '주소 바꾸기' }).click()
  await slack.getByLabel('Slack webhook 주소').fill(SLACK_URL)
  await slack.getByRole('button', { name: '바꾸기' }).click()
  await expect(slack.getByRole('button', { name: '바꾸기' })).toBeDisabled()
  await expect(slack.getByRole('button', { name: '취소' })).toBeDisabled()
  await expect(slack.getByLabel('Slack webhook 주소')).not.toBeEditable()
  answer()
  await expect(slack.getByRole('alert')).toContainText('다시 시도해 주세요')
  await slack.getByRole('button', { name: '취소' }).click()

  await slack.getByRole('button', { name: '연결 끊기' }).click()
  await expect(slack.getByRole('alert')).toHaveCount(0)
})

test('요청하는 동안 다른 창에서 연결한 채널의 조작도 막는다', async ({ page, context }) => {
  await page.clock.install()
  await login(page)
  await page.goto('/channels')
  await expect(card(page, 'Slack').getByText('연결하지 않음')).toBeVisible()
  // 다시 조회할 만큼 지난 시간. 요청을 보낸 뒤에 돌리면 응답을 기다리는 시간도 끝난다.
  await page.clock.fastForward('01:00')
  const answer = await holdRequests(page, '**/api/v1/me/channel-bindings/**')
  await submitWebhook(page, 'Slack', SLACK_URL)
  const other = await context.newPage()
  await other.goto('/channels')
  await connect(other, 'Slack', SLACK_URL)
  const slack = card(page, 'Slack')

  await page.evaluate(() => window.dispatchEvent(new Event('visibilitychange')))

  await expect(slack.getByRole('button', { name: '주소 바꾸기' })).toBeDisabled()
  await expect(slack.getByRole('button', { name: '연결 끊기' })).toBeDisabled()
  answer()
  await expect(slack.getByRole('button', { name: '주소 바꾸기' })).toBeEnabled()
})

test('인터넷이 끊기면 바로 알리고 다시 연결할 수 있다', async ({ page, context }) => {
  await login(page)
  await page.goto('/channels')
  const slack = card(page, 'Slack')
  await expect(slack.getByText('연결하지 않음')).toBeVisible()

  await context.setOffline(true)
  await submitWebhook(page, 'Slack', SLACK_URL)
  await expect(slack.getByRole('alert')).toContainText('서버에 연결할 수 없습니다')
  await context.setOffline(false)
  await connect(page, 'Slack', SLACK_URL)

  await expect(slack.getByRole('alert')).toHaveCount(0)
})

test('끊다가 실패한 뒤 다른 창에서 끊은 채널을 다시 연결하면 지난 실패를 지운다', async ({ page, context }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  const other = await context.newPage()
  await other.goto('/channels')
  const slack = card(page, 'Slack')
  // 처리한 뒤에 응답이 끊긴 요청
  await page.route('**/api/v1/me/channel-bindings/SLACK', async (route) => {
    await disconnect(other, 'Slack')
    await route.fulfill({ status: 502 })
  }, { times: 1 })

  await slack.getByRole('button', { name: '연결 끊기' }).click()
  await slack.getByRole('button', { name: '끊기', exact: true }).click()
  await expect(slack.getByRole('alert')).toContainText('다시 시도해 주세요')
  await connect(page, 'Slack', SLACK_URL)

  await expect(slack.getByRole('alert')).toHaveCount(0)
})

test('다시 조회하다가 실패해도 입력하던 주소를 지우지 않는다', async ({ page }) => {
  await page.clock.install()
  await login(page)
  await page.goto('/channels')
  await page.getByLabel('Slack webhook 주소').fill(SLACK_URL)

  await failRefetch(page, '/api/v1/me/channel-bindings')

  await expect(page.getByLabel('Slack webhook 주소')).toHaveValue(SLACK_URL)
})

test('채널을 연결하고 키워드를 등록해 끄고 삭제한다', async ({ page }) => {
  await login(page)
  await page.getByRole('link', { name: '채널 연결하기' }).click()
  await connect(page, 'Slack', SLACK_URL)
  await connect(page, 'Discord', DISCORD_URL)

  await page.getByRole('link', { name: '키워드' }).click()
  await register(page, '삼성전자')
  const item = page.getByRole('listitem').filter({ hasText: '삼성전자' })
  await expect(item.getByText('Slack, Discord')).toBeVisible()

  await item.getByRole('button', { name: '삼성전자 채널 바꾸기' }).click()
  await item.getByRole('checkbox', { name: 'Slack' }).uncheck()
  await item.getByRole('button', { name: '저장' }).click()
  await expect(item.getByText('Discord', { exact: true })).toBeVisible()

  await item.getByRole('switch').click()
  await expect(item.getByRole('switch')).not.toBeChecked()
  await page.reload()
  await expect(item.getByRole('switch')).not.toBeChecked()

  await removeKeyword(page, '삼성전자')
  await expect(page.getByText('등록한 키워드가 없습니다')).toBeVisible()
})

test('같은 키워드를 다시 등록하면 까닭을 알리고 입력을 남긴다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await page.goto('/')
  await register(page, 'TESLA')
  await expect(page.getByRole('heading', { name: 'TESLA' })).toBeVisible()

  await register(page, 'tesla')

  await expect(page.getByRole('alert')).toHaveText('이미 등록한 키워드입니다.')
  await expect(page.getByLabel('새 키워드')).toHaveValue('tesla')
})

test('화면 크기가 휴대폰이어도 가로로 넘치지 않는다', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await expectNoOverflow(page)
  await page.goto('/')
  await register(page, '가'.repeat(100))
  await expect(page.getByRole('switch')).toBeVisible()
  await expectNoOverflow(page)
  await page.goto('/received')
  await page.getByRole('listitem').getByRole('button').click()
  await expectNoOverflow(page)
})

test('다른 창에서 채널을 끊은 뒤 등록하면 채널을 다시 받고 입력을 남긴다', async ({ page, context }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await connect(page, 'Discord', DISCORD_URL)
  await page.goto('/')
  await expect(page.getByRole('checkbox', { name: 'Slack' })).toBeChecked()
  const other = await context.newPage()
  await other.goto('/channels')
  await disconnect(other, 'Slack')

  await register(page, '환율')

  await expect(page.getByRole('alert')).toContainText('연결이 끊긴 채널')
  await expect(page.getByRole('checkbox', { name: 'Slack' })).toHaveCount(0)
  await expect(page.getByLabel('새 키워드')).toHaveValue('환율')
  await page.getByRole('button', { name: '등록' }).click()
  await expect(page.getByRole('heading', { name: '환율' })).toBeVisible()
})

test('다른 창에서 삭제한 키워드를 삭제하면 목록에서 없앤다', async ({ page, context }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await page.goto('/')
  await register(page, '환율')
  await expect(page.getByRole('heading', { name: '환율' })).toBeVisible()
  const other = await context.newPage()
  await other.goto('/')
  await removeKeyword(other, '환율')
  await expect(other.getByText('등록한 키워드가 없습니다')).toBeVisible()

  await removeKeyword(page, '환율')

  await expect(page.getByText('등록한 키워드가 없습니다')).toBeVisible()
})

test('서버가 멈춰 있으면 등록 실패를 바로 알린다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await page.goto('/')
  await expect(page.getByRole('checkbox', { name: 'Slack' })).toBeChecked()
  // 응답하지 않는 다시 받기와 바로 실패하는 등록
  await page.route('**/api/v1/me/**', (route) =>
    route.request().method() === 'POST' ? route.fulfill({ status: 502 }) : new Promise(() => {}),
  )

  await register(page, '환율')

  await expect(page.getByRole('alert')).toContainText('다시 시도해 주세요')
  await expect(page.getByLabel('새 키워드')).toHaveValue('환율')
})

test('삭제에 실패하면 알리고 취소하거나 다른 조작을 하면 지난 실패를 지운다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await page.goto('/')
  await register(page, '환율')
  await page.route('**/api/v1/me/keywords/**', (route) =>
    route.request().method() === 'DELETE' ? route.fulfill({ status: 502 }) : route.fallback(),
  )

  await removeKeyword(page, '환율')
  await expect(page.getByRole('alert')).toContainText('다시 시도해 주세요')
  await page.getByRole('button', { name: '취소' }).click()
  await expect(page.getByRole('alert')).toHaveCount(0)

  await removeKeyword(page, '환율')
  await expect(page.getByRole('alert')).toBeVisible()
  await page.getByRole('switch', { name: '환율 알림 받기' }).click()

  await expect(page.getByText('꺼 둠')).toBeVisible()
  await expect(page.getByRole('alert')).toHaveCount(0)
})

test('요청이 끝날 때까지 그 키워드의 다른 조작을 막는다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await connect(page, 'Discord', DISCORD_URL)
  await page.goto('/')
  await register(page, '환율')
  const answer = await holdRequests(page, '**/api/v1/me/keywords/**')
  const channels = page.getByRole('group', { name: '환율 채널' })

  await page.getByRole('button', { name: '환율 채널 바꾸기' }).click()
  await channels.getByRole('checkbox', { name: 'Discord' }).uncheck()
  await channels.getByRole('button', { name: '저장' }).click()
  await expect(channels.getByRole('button', { name: '취소' })).toBeDisabled()
  await expect(channels.getByRole('checkbox', { name: 'Discord' })).toBeDisabled()
  await expect(page.getByRole('switch', { name: '환율 알림 받기' })).toBeDisabled()
  await expect(page.getByRole('button', { name: '환율 삭제' })).toBeDisabled()
  answer()

  await expect(page.getByRole('alert')).toContainText('다시 시도해 주세요')
  await expect(channels.getByRole('checkbox', { name: 'Discord' })).not.toBeChecked()
})

test('받은 요약의 제목을 눌러 내용을 읽고 접는다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await connect(page, 'Discord', DISCORD_URL)
  await page.goto('/')
  await register(page, '환율')
  await expect(page.getByRole('heading', { name: '환율' })).toBeVisible()

  await page.getByRole('link', { name: '받은 요약' }).click()
  const items = page.getByRole('listitem')
  await expect(items).toHaveCount(2)
  const slack = items.filter({ hasText: 'Slack' })
  const title = slack.getByRole('button', { name: '[환율] 환율 소식' })
  await expect(title).toHaveAttribute('aria-expanded', 'false')
  await expect(slack.getByText('환율의 요약입니다.')).toBeHidden()

  await title.click()
  await expect(slack.getByText('환율의 요약입니다.')).toBeVisible()
  await expect(items.filter({ hasText: 'Discord' }).getByText('환율의 요약입니다.')).toBeHidden()

  await title.click()
  await expect(slack.getByText('환율의 요약입니다.')).toBeHidden()
})

test('받은 요약이 없으면 알린다', async ({ page }) => {
  await login(page)

  await page.getByRole('link', { name: '받은 요약' }).click()

  await expect(page.getByText('받은 요약이 없습니다')).toBeVisible()
  await expect(page.getByRole('button', { name: '더 보기' })).toHaveCount(0)
})

test('더 보기에 실패하면 읽던 목록을 두고 알리고 다시 누르면 이어서 읽는다', async ({ page }) => {
  await login(page)
  let lastPageStatus = 400
  await page.route(
    (url) => url.pathname === '/api/v1/me/notifications',
    async (route) => {
      const params = new URL(route.request().url()).searchParams
      const cursor = params.get('cursor')
      if (params.get('size') !== '20') return route.fulfill({ status: 400 })
      if (cursor === null) return route.fulfill({ json: received('최근 소식', 'next+page/1') })
      if (lastPageStatus !== 200 || cursor !== 'next+page/1') return route.fulfill({ status: lastPageStatus })
      return route.fulfill({ json: received('지난 소식', null) })
    },
  )
  await page.getByRole('link', { name: '받은 요약' }).click()

  await page.getByRole('button', { name: '더 보기' }).click()
  await expect(page.getByRole('alert')).toContainText('다시 시도해 주세요')
  await expect(page.getByRole('heading', { name: '최근 소식' })).toBeVisible()
  lastPageStatus = 200
  await page.getByRole('button', { name: '더 보기' }).click()

  await expect(page.getByRole('listitem')).toHaveText([/최근 소식/, /지난 소식/])
  await expect(page.getByRole('alert')).toHaveCount(0)
  await expect(page.getByRole('button', { name: '더 보기' })).toHaveCount(0)
})

test('형식이 다른 webhook 주소는 연결하지 않는다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')

  await submitWebhook(page, 'Slack', DISCORD_URL)

  await expect(page.getByRole('alert')).toContainText('형식이 맞지 않습니다')
})

test('연결을 끊은 채널을 키워드에서 알린다', async ({ page }) => {
  await login(page)
  await page.goto('/channels')
  await connect(page, 'Slack', SLACK_URL)
  await connect(page, 'Discord', DISCORD_URL)
  await page.goto('/')
  await register(page, '환율')
  await expect(page.getByRole('heading', { name: '환율' })).toBeVisible()

  await page.goto('/channels')
  await disconnect(page, 'Slack')

  await page.getByRole('link', { name: '키워드' }).click()
  await expect(page.getByText('Slack 연결이 끊겨')).toBeVisible()
})

test('다시 조회하다가 실패해도 보던 화면을 유지한다', async ({ page }) => {
  await page.clock.install()
  await login(page)

  const failed = await failRefetch(page, '/api/v1/me')

  expect(failed).toBeGreaterThan(1)
  await expect(page.getByRole('heading', { name: '키워드' })).toBeVisible()
  await expect(page.getByRole('alert')).toHaveCount(0)
})

test('쓰던 중에 세션이 끝나면 로그인 화면에서 알린다', async ({ page, context }) => {
  await login(page)
  await page.goto('/channels')
  // 화면의 첫 조회가 끝난 뒤의 세션 만료 (조회 중에 지우면 입력란이 나오기 전에 로그인 화면으로 넘어감)
  await expect(page.getByLabel('Slack webhook 주소')).toBeVisible()
  await context.clearCookies()

  await submitWebhook(page, 'Slack', SLACK_URL)

  await expect(page).toHaveURL('/login?error=session_expired')
  await expect(page.getByRole('alert')).toContainText('다시 로그인해 주세요')
})

test('로그아웃하면 뒤로 가도 화면이 보이지 않는다', async ({ page }) => {
  await login(page)
  await page.getByRole('link', { name: '내 정보' }).click()
  await expect(page.getByText('user@google.example')).toBeVisible()

  await page.getByRole('button', { name: '로그아웃' }).click()
  await expect(page).toHaveURL('/login')
  await page.goBack()

  await expect(page).toHaveURL('/login')
})

async function login(page: Page): Promise<void> {
  await page.goto('/login')
  await page.getByRole('link', { name: 'Google로 계속하기' }).click()
  await expect(page.getByRole('heading', { name: '키워드' })).toBeVisible()
}

async function disconnect(page: Page, channel: string): Promise<void> {
  await card(page, channel).getByRole('button', { name: '연결 끊기' }).click()
  await card(page, channel).getByRole('button', { name: '끊기', exact: true }).click()
  await expect(card(page, channel).getByText('연결하지 않음')).toBeVisible()
}

function card(page: Page, channel: string) {
  return page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: channel }) })
}

async function connect(page: Page, channel: string, url: string): Promise<void> {
  await submitWebhook(page, channel, url)
  await expect(card(page, channel).getByText('연결됨')).toBeVisible()
}

async function submitWebhook(page: Page, channel: string, url: string): Promise<void> {
  await page.getByLabel(`${channel} webhook 주소`).fill(url)
  await card(page, channel).getByRole('button', { name: '연결' }).click()
}

async function register(page: Page, name: string): Promise<void> {
  await page.getByLabel('새 키워드').fill(name)
  await page.getByRole('button', { name: '등록' }).click()
}

async function removeKeyword(page: Page, name: string): Promise<void> {
  await page.getByRole('button', { name: `${name} 삭제` }).click()
  await page.getByRole('button', { name: '삭제하기' }).click()
}

/** 알림 한 건이 담긴 받은 알림 응답을 만드는 함수. */
function received(message: string, nextCursor: string | null) {
  const notification = {
    notificationId: message,
    channel: 'SLACK',
    keywords: ['환율'],
    message,
    requestedAt: '2026-07-13T00:00:00Z',
  }
  return { success: true, data: { notifications: [notification], nextCursor }, error: null }
}

async function expectNoOverflow(page: Page): Promise<void> {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
}

/** [url]로 가는 요청을 붙잡고, 부르면 모두 502로 답하는 함수를 돌려주는 함수. */
async function holdRequests(page: Page, url: string): Promise<() => void> {
  let answer = (): void => {}
  const answered = new Promise<void>((resolve) => {
    answer = resolve
  })
  await page.route(url, async (route) => {
    await answered
    await route.fulfill({ status: 502 })
  })
  return answer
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
