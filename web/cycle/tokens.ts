import { expect, type Page } from '@playwright/test'

/** 서명한 JWT의 header와 payload. */
const JWT = /eyJ[\w-]+\.eyJ[\w-]+/

/** 이제부터 [page]가 받는 응답과 여는 주소를 모아, 토큰이 브라우저에 닿지 않았는지 확인하는 함수를 돌려주는 함수. */
export function watchTokens(page: Page): () => Promise<void> {
  const seen: Promise<string>[] = []
  page.on('request', (request) => seen.push(Promise.resolve(request.url())))
  page.on('response', (response) => {
    // redirect 응답에는 본문이 없다.
    seen.push(response.text().catch(() => ''))
    seen.push(response.allHeaders().then((headers) => JSON.stringify(headers)))
  })

  return async () => {
    const stored = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }, document.cookie]))
    const received = await Promise.all(seen)
    expect(received.some((it) => it.includes('"success":true'))).toBe(true)
    expect([...received, stored].filter((it) => JWT.test(it))).toEqual([])
  }
}
