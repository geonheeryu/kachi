import { randomUUID } from 'node:crypto'
import type { IncomingMessage, ServerResponse } from 'node:http'
import type { Plugin } from 'vite'
import type { Me } from '../src/api/types'

const SESSION_COOKIE = 'fake-session'
const CSRF_HEADER = 'X-CSRF-TOKEN'

/** 브라우저 하나의 로그인 상태와 데이터. */
interface FakeSession {
  me: Me
  csrfToken: string
}

/** 응답으로 내보낼 오류. */
class FakeError extends Error {
  readonly status: number
  readonly code: string

  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

/**
 * gateway 없이 화면을 띄우는 개발 서버용 가짜 gateway.
 *
 * gateway와 user-service의 응답 형식과 오류 코드를 따르고, 데이터는 메모리에만 둔다.
 */
export function fakeGateway(): Plugin {
  const sessions = new Map<string, FakeSession>()

  return {
    name: 'fake-gateway',
    configureServer(server) {
      server.middlewares.use((request, response, next) => {
        if (!handle(sessions, request, response)) next()
      })
    },
  }
}

function handle(sessions: Map<string, FakeSession>, request: IncomingMessage, response: ServerResponse): boolean {
  const path = new URL(request.url ?? '/', 'http://localhost').pathname
  const method = request.method ?? 'GET'

  const login = /^\/oauth2\/authorization\/(google|kakao|naver)$/.exec(path)
  if (login?.[1]) {
    const sessionId = randomUUID()
    sessions.set(sessionId, newSession(login[1]))
    response.writeHead(302, {
      Location: '/',
      'Set-Cookie': `${SESSION_COOKIE}=${sessionId}; Path=/; HttpOnly; SameSite=Strict`,
    })
    response.end()
    return true
  }

  if (path !== '/csrf' && path !== '/logout' && !path.startsWith('/api/')) {
    return false
  }

  try {
    const sessionId = cookieOf(request, SESSION_COOKIE)
    const session = sessionId === undefined ? undefined : sessions.get(sessionId)
    if (sessionId === undefined || session === undefined) {
      throw new FakeError(401, 'LOGIN_REQUIRED', '로그인이 필요합니다')
    }
    if (method !== 'GET' && request.headers[CSRF_HEADER.toLowerCase()] !== session.csrfToken) {
      throw new FakeError(403, 'INVALID_CSRF_TOKEN', '요청을 확인할 수 없습니다')
    }
    if (method === 'POST' && path === '/logout') {
      sessions.delete(sessionId)
      response.writeHead(204, { 'Set-Cookie': `${SESSION_COOKIE}=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0` })
      response.end()
      return true
    }

    const result = route(session, method, path)
    send(response, result.status, result.data === undefined ? undefined : success(result.data))
  } catch (error) {
    if (!(error instanceof FakeError)) throw error
    send(response, error.status, {
      success: false,
      data: null,
      error: { code: error.code, message: error.message },
    })
  }
  return true
}

function route(session: FakeSession, method: string, path: string): { status: number; data?: unknown } {
  switch (`${method} ${path}`) {
    case 'GET /api/v1/me':
      return { status: 200, data: session.me }
    case 'GET /csrf':
      return { status: 200, data: { headerName: CSRF_HEADER, token: session.csrfToken } }
  }
  throw new FakeError(404, 'NOT_FOUND', '없는 경로입니다')
}

function newSession(provider: string): FakeSession {
  return {
    me: {
      id: randomUUID(),
      email: `user@${provider}.example`,
      nickname: '홍길동',
      status: 'ACTIVE',
      role: 'USER',
      authProvider: provider.toUpperCase() as Me['authProvider'],
      registeredAt: new Date().toISOString(),
    },
    csrfToken: randomUUID(),
  }
}

function cookieOf(request: IncomingMessage, name: string): string | undefined {
  return request.headers.cookie
    ?.split('; ')
    .find((it) => it.startsWith(`${name}=`))
    ?.slice(name.length + 1)
}

function success(data: unknown): unknown {
  return { success: true, data, error: null }
}

function send(response: ServerResponse, status: number, body?: unknown): void {
  response.writeHead(status, body === undefined ? {} : { 'Content-Type': 'application/json' })
  response.end(body === undefined ? undefined : JSON.stringify(body))
}
