import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ApiError, forgetCsrfToken, request } from './client'
import { messageOf } from './messages'

const fetchMock = vi.fn<typeof fetch>()

beforeEach(() => {
  forgetCsrfToken()
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => vi.unstubAllGlobals())

test('조회는 CSRF token 없이 보내고 data를 돌려준다', async () => {
  fetchMock.mockResolvedValueOnce(ok({ id: '1' }))

  await expect(request('GET', '/api/v1/me')).resolves.toEqual({ id: '1' })

  expect(paths()).toEqual(['/api/v1/me'])
})

test('쓰기를 이어서 보내면 CSRF token을 한 번만 받는다', async () => {
  fetchMock
    .mockResolvedValueOnce(ok({ headerName: 'X-CSRF-TOKEN', token: 't1' }))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))

  await request('DELETE', '/a')
  await request('DELETE', '/b')

  expect(paths()).toEqual(['/csrf', '/a', '/b'])
  expect(header(2, 'X-CSRF-TOKEN')).toBe('t1')
})

test('CSRF token이 옛 것이면 새로 받아 다시 보낸다', async () => {
  fetchMock
    .mockResolvedValueOnce(ok({ headerName: 'X-CSRF-TOKEN', token: 'old' }))
    .mockResolvedValueOnce(failure(403, 'INVALID_CSRF_TOKEN'))
    .mockResolvedValueOnce(ok({ headerName: 'X-CSRF-TOKEN', token: 'new' }))
    .mockResolvedValueOnce(ok('saved'))

  await expect(request('POST', '/a', {})).resolves.toBe('saved')

  expect(header(3, 'X-CSRF-TOKEN')).toBe('new')
})

test('새로 받은 CSRF token도 거절되면 더 보내지 않는다', async () => {
  fetchMock.mockImplementation((path) =>
    Promise.resolve(
      path === '/csrf' ? ok({ headerName: 'X-CSRF-TOKEN', token: 't' }) : failure(403, 'INVALID_CSRF_TOKEN'),
    ),
  )

  await expect(request('POST', '/a', {})).rejects.toMatchObject({ status: 403 })

  expect(paths()).toEqual(['/csrf', '/a', '/csrf', '/a'])
})

test('CSRF token을 받지 못하면 다음 쓰기에서 다시 받는다', async () => {
  fetchMock
    .mockResolvedValueOnce(failure(503, 'UNAVAILABLE'))
    .mockResolvedValueOnce(ok({ headerName: 'X-CSRF-TOKEN', token: 't' }))
    .mockResolvedValueOnce(ok('saved'))

  await expect(request('POST', '/a', {})).rejects.toMatchObject({ status: 503 })
  await expect(request('POST', '/a', {})).resolves.toBe('saved')
})

test('JSON이 아닌 오류 응답은 상태 코드만 전한다', async () => {
  fetchMock.mockResolvedValueOnce(new Response('<html>', { status: 502 }))

  await expect(request('GET', '/a')).rejects.toMatchObject({ status: 502, code: 'UNKNOWN' })
})

test('서버에 닿지 못하면 연결 문제로 알린다', async () => {
  fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))

  const error = await request('GET', '/a').catch((it: unknown) => it)

  expect(error).toBeInstanceOf(ApiError)
  expect(messageOf(error)).toContain('연결할 수 없습니다')
})

test('응답이 정한 시간 안에 오지 않으면 연결 문제로 알린다', async () => {
  const timeout = vi.spyOn(AbortSignal, 'timeout').mockReturnValue(AbortSignal.abort())
  fetchMock.mockImplementationOnce((_, init) =>
    init?.signal?.aborted ? Promise.reject(new DOMException('', 'TimeoutError')) : new Promise(() => {}),
  )

  await expect(request('GET', '/a')).rejects.toMatchObject({ status: 0, code: 'NETWORK' })

  expect(timeout).toHaveBeenCalledWith(30_000)
  timeout.mockRestore()
})

function ok(data: unknown): Response {
  return Response.json({ success: true, data, error: null })
}

function failure(status: number, code: string): Response {
  return Response.json({ success: false, data: null, error: { code, message: '' } }, { status })
}

function paths(): unknown[] {
  return fetchMock.mock.calls.map(([path]) => path)
}

function header(call: number, name: string): string | null {
  return new Headers(fetchMock.mock.calls[call]?.[1]?.headers).get(name)
}
