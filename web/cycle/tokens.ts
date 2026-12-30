import { expect, type Page } from '@playwright/test'

/** 서명한 JWT의 header와 payload. */
const JWT = /eyJ[\w-]+\.eyJ[\w-]+/

/** 브라우저에 닿은 토큰을 찾는 감시. */
export interface TokenWatch {
  /** 지금 화면이 받는 응답을 끝까지 읽는 함수. 다른 문서를 열면 앞 문서의 응답은 읽을 수 없다. */
  readAll: () => Promise<void>

  /** 지금까지 토큰이 닿지 않았는지 확인하는 함수. */
  expectNone: () => Promise<void>
}

/** 이제부터 [page]가 받는 응답과 여는 주소를 모으는 함수. */
export function watchTokens(page: Page): TokenWatch {
  const seen: Promise<string>[] = []
  const unread: string[] = []
  page.on('request', (request) => seen.push(Promise.resolve(request.url())))
  page.on('response', (response) => {
    // redirect 응답에는 본문이 없다.
    const redirected = response.status() >= 300 && response.status() < 400
    if (!redirected) {
      seen.push(
        response.text().catch((error: unknown) => {
          unread.push(`${response.status()} ${response.url()} ${String(error)}`)
          return ''
        }),
      )
    }
    seen.push(response.allHeaders().then((headers) => JSON.stringify(headers)))
  })

  async function readAll() {
    await page.waitForLoadState('networkidle')
    await Promise.all(seen)
  }

  async function expectNone() {
    const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie]))
    const received = await Promise.all(seen)
    expect(unread, '본문을 읽지 못해 확인하지 못한 응답').toEqual([])
    expect(received.some((it) => it.includes('"success":true'))).toBe(true)
    expect([...received, stored].filter((it) => JWT.test(it))).toEqual([])
  }

  return { readAll, expectNone }
}
