import { randomUUID } from 'node:crypto'
import type { IncomingMessage, ServerResponse } from 'node:http'
import type { Plugin } from 'vite'
import type { Channel, ChannelBinding, Me, ReceivedNotification, Subscription } from '../src/api/types'

const SESSION_COOKIE = 'fake-session'
const CSRF_HEADER = 'X-CSRF-TOKEN'
const WEBHOOK_PREFIXES: Partial<Record<Channel, string[]>> = {
  SLACK: ['https://hooks.slack.com/'],
  DISCORD: ['https://discord.com/api/webhooks/', 'https://discordapp.com/api/webhooks/'],
}

/** 브라우저 하나의 로그인 상태와 데이터. */
interface FakeSession {
  me: Me
  csrfToken: string
  bindings: ChannelBinding[]
  subscriptions: Subscription[]
  received: ReceivedNotification[]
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
 * gateway, user-service, notification-service의 응답 형식과 오류 코드를 따르고, 데이터는 메모리에만 둔다.
 */
export function fakeGateway(): Plugin {
  const sessions = new Map<string, FakeSession>()

  return {
    name: 'fake-gateway',
    configureServer(server) {
      server.middlewares.use((request, response, next) => {
        handle(sessions, request, response).then((handled) => {
          if (!handled) next()
        }, next)
      })
    },
  }
}

async function handle(
  sessions: Map<string, FakeSession>,
  request: IncomingMessage,
  response: ServerResponse,
): Promise<boolean> {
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

    const result = route(session, method, path, await bodyOf(request))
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

function route(
  session: FakeSession,
  method: string,
  path: string,
  body: Record<string, unknown>,
): { status: number; data?: unknown } {
  const [, resource, id] = /^\/api\/v1\/me(?:\/(keywords|channel-bindings|notifications)(?:\/([^/]+))?)?$/.exec(path) ?? []

  switch (`${method} ${resource ?? 'me'}${id === undefined ? '' : '/id'}`) {
    case 'GET me':
      if (path === '/api/v1/me') return { status: 200, data: session.me }
      break
    case 'GET keywords':
      return { status: 200, data: session.subscriptions }
    case 'POST keywords':
      return { status: 201, data: register(session, body) }
    case 'PATCH keywords/id':
      return { status: 200, data: update(session, subscriptionOf(session, id), body) }
    case 'DELETE keywords/id': {
      const target = subscriptionOf(session, id)
      session.subscriptions = session.subscriptions.filter((it) => it !== target)
      return { status: 204 }
    }
    case 'GET channel-bindings':
      return { status: 200, data: session.bindings }
    case 'PUT channel-bindings/id':
      return { status: 200, data: bind(session, id as Channel, body) }
    case 'DELETE channel-bindings/id':
      revoke(session, id as Channel)
      return { status: 204 }
    case 'GET notifications':
      return { status: 200, data: { notifications: session.received, nextCursor: null } }
  }
  if (path === '/csrf') {
    return { status: 200, data: { headerName: CSRF_HEADER, token: session.csrfToken } }
  }
  throw new FakeError(404, 'NOT_FOUND', '없는 경로입니다')
}

function textOf(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function register(session: FakeSession, body: Record<string, unknown>): Subscription {
  const name = textOf(body.name)
  if (name.length === 0 || name.length > 100) {
    throw new FakeError(400, 'INVALID_REQUEST', '키워드는 1자부터 100자까지입니다')
  }
  const channels = activeChannels(session, body.channels)
  const canonicalKey = name.normalize('NFKC').toLowerCase().replace(/\s+/g, ' ')
  if (session.subscriptions.some((it) => it.canonicalKey === canonicalKey)) {
    throw new FakeError(409, 'DUPLICATE_SUBSCRIPTION', `이미 구독 중인 키워드입니다: ${name}`)
  }

  const subscription: Subscription = {
    id: randomUUID(),
    keywordId: randomUUID(),
    name,
    canonicalKey,
    channels,
    enabled: true,
    registeredAt: new Date().toISOString(),
    disabledAt: null,
  }
  session.subscriptions.push(subscription)
  session.received.unshift(...channels.map((channel) => summaryOf(subscription, channel)))
  return subscription
}

/** 등록한 키워드의 첫 요약이 [channel]로 간 것처럼 만든 알림을 돌려주는 함수. */
function summaryOf(subscription: Subscription, channel: Channel): ReceivedNotification {
  return {
    notificationId: randomUUID(),
    channel,
    keywords: [subscription.canonicalKey],
    message: `[${subscription.name}] ${subscription.name} 소식\n\n${subscription.name}의 요약입니다.\n\n감성 중립 · 기사 3건`,
    requestedAt: new Date().toISOString(),
  }
}

function update(session: FakeSession, subscription: Subscription, body: Record<string, unknown>): Subscription {
  if (body.channels !== undefined) {
    subscription.channels = activeChannels(session, body.channels)
  }
  if (typeof body.enabled === 'boolean') {
    subscription.enabled = body.enabled
    subscription.disabledAt = body.enabled ? null : new Date().toISOString()
  }
  return subscription
}

function activeChannels(session: FakeSession, value: unknown): Channel[] {
  const channels = Array.isArray(value) ? (value as Channel[]) : []
  if (channels.length === 0) {
    throw new FakeError(400, 'INVALID_REQUEST', '채널이 필요합니다')
  }
  for (const channel of channels) {
    if (!session.bindings.some((it) => it.channel === channel && it.status === 'ACTIVE')) {
      throw new FakeError(409, 'CHANNEL_BINDING_NOT_ACTIVE', `연결된 채널이 아닙니다: channel=${channel}`)
    }
  }
  return channels
}

function bind(session: FakeSession, channel: Channel, body: Record<string, unknown>): ChannelBinding {
  const url = textOf(body.webhookUrl)
  if (!WEBHOOK_PREFIXES[channel]?.some((prefix) => url.startsWith(prefix) && url.length > prefix.length)) {
    throw new FakeError(400, 'INVALID_CHANNEL_ADDRESS', '채널 주소의 형식이 아닙니다')
  }
  const binding: ChannelBinding = {
    channel,
    status: 'ACTIVE',
    addressMasked: `${new URL(url).origin}/****`,
    boundAt: new Date().toISOString(),
    revokedAt: null,
  }
  session.bindings = [...session.bindings.filter((it) => it.channel !== channel), binding]
  return binding
}

function revoke(session: FakeSession, channel: Channel): void {
  const binding = session.bindings.find((it) => it.channel === channel)
  if (binding === undefined) {
    throw new FakeError(404, 'CHANNEL_BINDING_NOT_FOUND', '채널 바인딩을 찾을 수 없습니다')
  }
  binding.status = 'REVOKED'
  binding.addressMasked = null
  binding.revokedAt = new Date().toISOString()
}

function subscriptionOf(session: FakeSession, id: string | undefined): Subscription {
  const subscription = session.subscriptions.find((it) => it.id === id)
  if (subscription === undefined) {
    throw new FakeError(404, 'SUBSCRIPTION_NOT_FOUND', '구독을 찾을 수 없습니다')
  }
  return subscription
}

function newSession(provider: string): FakeSession {
  return {
    me: {
      id: randomUUID(),
      email: `user@${provider}.example`,
      nickname: '홍길동',
      status: 'ACTIVE',
      authProvider: provider.toUpperCase() as Me['authProvider'],
      registeredAt: new Date().toISOString(),
    },
    csrfToken: randomUUID(),
    bindings: [],
    subscriptions: [],
    received: [],
  }
}

function cookieOf(request: IncomingMessage, name: string): string | undefined {
  return request.headers.cookie
    ?.split('; ')
    .find((it) => it.startsWith(`${name}=`))
    ?.slice(name.length + 1)
}

async function bodyOf(request: IncomingMessage): Promise<Record<string, unknown>> {
  const chunks: Buffer[] = []
  for await (const chunk of request) chunks.push(chunk as Buffer)
  const text = Buffer.concat(chunks).toString('utf8')
  return text === '' ? {} : (JSON.parse(text) as Record<string, unknown>)
}

function success(data: unknown): unknown {
  return { success: true, data, error: null }
}

function send(response: ServerResponse, status: number, body?: unknown): void {
  response.writeHead(status, body === undefined ? {} : { 'Content-Type': 'application/json' })
  response.end(body === undefined ? undefined : JSON.stringify(body))
}
