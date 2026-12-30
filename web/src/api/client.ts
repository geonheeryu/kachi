type Method = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

interface Envelope<T> {
  data: T | null
  error: { code: string; message: string } | null
}

interface CsrfToken {
  headerName: string
  token: string
}

/** 서버가 거절했거나 닿지 못한 요청. 닿지 못했으면 `status`가 0이다. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string

  constructor(status: number, code: string) {
    super(`${status} ${code}`)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

/** 응답을 기다리는 시간(ms). gateway가 서비스를 기다리는 시간보다 길다. */
const RESPONSE_TIMEOUT_MS = 30_000

let csrfToken: Promise<CsrfToken> | undefined

/** 세션이 바뀌어 CSRF token을 다시 받아야 할 때 부르는 함수. */
export function forgetCsrfToken(): void {
  csrfToken = undefined
}

/**
 * gateway로 요청을 보내고 응답의 `data`를 돌려주는 함수.
 *
 * CSRF token이 옛 것이라 거절되면 새로 받아 한 번만 다시 보낸다.
 */
export async function request<T>(method: Method, path: string, body?: unknown): Promise<T> {
  if (method === 'GET') {
    return send<T>(method, path, {}, body)
  }
  try {
    return await send<T>(method, path, await csrfHeader(), body)
  } catch (error) {
    if (!(error instanceof ApiError) || error.code !== 'INVALID_CSRF_TOKEN') throw error
    forgetCsrfToken()
    return send<T>(method, path, await csrfHeader(), body)
  }
}

async function csrfHeader(): Promise<Record<string, string>> {
  csrfToken ??= send<CsrfToken>('GET', '/csrf', {})
  try {
    const { headerName, token } = await csrfToken
    return { [headerName]: token }
  } catch (error) {
    forgetCsrfToken()
    throw error
  }
}

async function send<T>(method: Method, path: string, headers: Record<string, string>, body?: unknown): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: {
      Accept: 'application/json',
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
      ...headers,
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    signal: AbortSignal.timeout(RESPONSE_TIMEOUT_MS),
  }).catch(() => {
    throw new ApiError(0, 'NETWORK')
  })

  if (response.status === 204) {
    return undefined as T
  }
  const envelope = (await response.json().catch(() => null)) as Envelope<T> | null
  if (!response.ok || envelope === null) {
    throw new ApiError(response.status, envelope?.error?.code ?? 'UNKNOWN')
  }
  return envelope.data as T
}
