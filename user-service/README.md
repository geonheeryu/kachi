# user-service

사용자 인증, 사용자 상태, 키워드 구독, 채널 바인딩을 관리하는 서비스다.

`collector-service`·`ai-service`는 수집 대상 키워드를 직접 소유하지 않고 이 서비스의 internal API에서 활성 키워드를 조회한다.
notification-routing과 notification-worker는 같은 internal API로 키워드·역할의 수신자와 수신 주소를 조회한다.

## 구현 상태

- `User`, `Keyword`(canonical), `Subscription`, `ChannelBinding` 도메인 모델
- OAuth2 provider 기반 사용자 식별
- Google, Kakao, Naver OAuth2 사용자 정보 정규화
- JWT access token / refresh token 발급
- 설정한 아이디와 비밀번호로 하는 관리자 로그인
- Redis 기반 refresh token 저장, 회전, 로그아웃
- MySQL 기반 사용자/키워드/구독/채널 바인딩 persistence adapter (바인딩 주소는 AES-256-GCM 암호문)
- 내 정보 조회, 탈퇴 API
- 내 키워드 구독 등록, 조회, 수정, 삭제 API
- 내 채널 바인딩 등록(Slack·Discord webhook, Telegram 연결 링크), 조회, 해지 API
- 활성 키워드, 키워드·역할별 수신자, 구독 수신자 페이지, 수신 주소, Telegram 연결 internal API
- Spring Security 기반 JWT 인증 필터
- Actuator `health`, `prometheus` endpoint

## API

HTTP API는 `/api/v1` prefix를 사용한다. 토큰의 공개 키를 조회하는 `/.well-known/jwks.json`에는 prefix가 없다.

### Auth

로그인 코드의 교환, 토큰 재발급, 로그아웃, 관리자 로그인은 gateway의 서비스 토큰으로만 부르는 API라 아래 Internal에 있다. 토큰의 서명을 확인할 공개 키 조회:

```http
GET /.well-known/jwks.json
```

```json
{
  "keys": [
    { "kty": "RSA", "use": "sig", "alg": "RS256", "kid": "...", "n": "...", "e": "AQAB" }
  ]
}
```

서명 키의 공개 키와 `kachi.jwt.additional-public-keys`의 공개 키를 모두 답한다. 인증 없이 조회한다.

### User

내 정보 조회:

```http
GET /api/v1/me
Authorization: Bearer {accessToken}
```

내 계정 탈퇴:

```http
DELETE /api/v1/me
Authorization: Bearer {accessToken}
```

### Keyword 구독

키워드는 정규화 값(`canonicalKey`) 하나에 행 하나인 canonical 키워드이고, 사용자별 관심은 구독(`Subscription`)이 가진다.
`Tesla`, `tesla`, ` TESLA `는 같은 키워드다. 이름 변경은 없다 — 이름이 다르면 다른 키워드다.

내 구독 목록 조회:

```http
GET /api/v1/me/keywords
Authorization: Bearer {accessToken}
```

구독 등록:

```http
POST /api/v1/me/keywords
Authorization: Bearer {accessToken}
```

```json
{
  "name": "NVIDIA",
  "channels": ["SLACK", "TELEGRAM"]
}
```

응답에는 `id`(구독), `keywordId`, `name`(최초 등록 원문), `canonicalKey`, `channels`, `enabled`가 온다.
같은 사용자가 같은 canonical 키워드를 다시 등록하면 `409 DUPLICATE_SUBSCRIPTION`이다.
채널마다 그 사용자의 바인딩이 `ACTIVE`여야 한다. 아니면 `409 CHANNEL_BINDING_NOT_ACTIVE`다. 
먼저 아래 [채널 바인딩]으로 채널을 연결한다.

구독 수정(채널·활성 여부):

```http
PATCH /api/v1/me/keywords/{subscriptionId}
Authorization: Bearer {accessToken}
```

```json
{
  "channels": ["DISCORD"],
  "enabled": true
}
```

`enabled=false`인 구독은 수집·요약·알림 대상에서 제외된다.

구독 삭제:

```http
DELETE /api/v1/me/keywords/{subscriptionId}
Authorization: Bearer {accessToken}
```

204를 돌려준다. 구독이 없으면 `404 SUBSCRIPTION_NOT_FOUND`, 다른 사용자의 구독이면 `403 SUBSCRIPTION_ACCESS_DENIED`다.

### 채널 바인딩

채널 바인딩은 사용자가 그 채널로 알림을 받을 주소다. 사용자·채널당 하나이며, 재등록·해지·재연결은 같은 행의 상태 전이다.
주소는 암호화해 저장하고 응답에는 마스킹한 값만 나간다.

| 상태 | 뜻 |
| --- | --- |
| `PENDING` | Telegram 연결 링크를 발급했고 chat id가 아직 없다 |
| `ACTIVE` | 주소가 있고 발송할 수 있다 |
| `REVOKED` | 사용자가 해지했다. 주소는 지워져 있다 |

내 바인딩 목록:

```http
GET /api/v1/me/channel-bindings
Authorization: Bearer {accessToken}
```

```json
{ "success": true, "data": [{ "channel": "SLACK", "status": "ACTIVE", "addressMasked": "https://hooks.slack.com/****", "boundAt": "…", "revokedAt": null }], "error": null }
```

Slack·Discord 연결 — 자기 incoming webhook URL을 등록한다. 즉시 `ACTIVE`가 된다:

```http
PUT /api/v1/me/channel-bindings/SLACK
Authorization: Bearer {accessToken}
```

```json
{ "webhookUrl": "https://hooks.slack.com/services/…" }
```

Slack은 `https://hooks.slack.com/`, Discord는 `https://discord.com/api/webhooks/`나 `https://discordapp.com/api/webhooks/`로 시작하고, 그 뒤는 영문, 숫자, `/ _ - ? = &`만 쓸 수 있다. 아니면 `400 INVALID_CHANNEL_ADDRESS`다.

Telegram 연결 — 본문 없이 호출하면 연결 링크를 돌려주고 바인딩은 `PENDING`이 된다:

```http
PUT /api/v1/me/channel-bindings/TELEGRAM
Authorization: Bearer {accessToken}
```

```json
{ "success": true, "data": { "linkUrl": "https://t.me/kachi_local_bot?start=…", "expiresAt": "…" }, "error": null }
```

사용자가 링크를 열어 봇에 `/start <token>`을 보내면 봇 수신기가 아래 internal API로 chat id를 넘겨 `ACTIVE`가 된다. 봇 수신기는 (계획, 미구현)이고 internal API만 있다. 링크는 10분 뒤 만료되며 다시 PUT하면 새 링크가 나온다.

해지:

```http
DELETE /api/v1/me/channel-bindings/{channel}
Authorization: Bearer {accessToken}
```

204를 돌려주고 주소를 지운다. 해지해도 그 채널을 쓰는 구독은 그대로이며 수신자 조회에서만 빠진다. 다시 연결하면 구독이 그대로 살아난다.

### Internal

internal API는 `/api/v1/internal/**`이며 서비스 토큰을 `X-Internal-Token` 헤더로 받는다. 로그인 토큰은 받지 않는다.

| API | 부를 수 있는 호출자 |
| --- | --- |
| `GET /internal/keywords/active` | collector-service, ai-service |
| `POST /internal/subscriptions/recipients/search` | notification-routing |
| `GET /internal/users` | notification-routing |
| `GET /internal/users/{userId}/channel-bindings/{channel}` | notification-worker |
| `POST /internal/channel-bindings/telegram/link` | Telegram 봇 수신기 |
| `POST /internal/auth/login-codes/exchange` | gateway |
| `POST /internal/auth/token/refresh` | gateway |
| `POST /internal/auth/logout` | gateway |
| `POST /internal/auth/admin/login` | gateway |
| `POST /internal/auth/admin/token/refresh` | gateway |
| `POST /internal/auth/admin/logout` | gateway |

토큰이 없거나 모르는 값이면 `401 SERVICE_TOKEN_REQUIRED`, 호출자에게 허락되지 않은 API면 `403 SERVICE_CALLER_NOT_ALLOWED`다.
응답은 모두 `{ "success", "data", "error" }`로 감싼다.

로그인 코드를 토큰으로 교환:

```http
POST /api/v1/internal/auth/login-codes/exchange
X-Internal-Token: {서비스 토큰}
```

```json
{
  "code": "...",
  "browserKey": "..."
}
```

`browserKey`는 로그인을 시작한 브라우저를 알아보는 난수다. 코드는 1분 안에 한 번만 쓸 수 있고, 교환에 실패해도 다시 쓸 수 없다.

토큰 재발급과 로그아웃:

```http
POST /api/v1/internal/auth/token/refresh
POST /api/v1/internal/auth/logout
X-Internal-Token: {서비스 토큰}
```

```json
{
  "refreshToken": "..."
}
```

로그아웃은 refresh token 저장소에서 해당 token을 제거해 추가 재발급을 막는다.

교환과 재발급의 응답:

```json
{
  "success": true,
  "data": {
    "accessToken": "...",
    "accessTokenExpiresAt": "2026-12-30T04:15:00Z",
    "refreshToken": "...",
    "refreshTokenExpiresAt": "2027-01-13T04:00:00Z"
  },
  "error": null
}
```

관리자 로그인:

```http
POST /api/v1/internal/auth/admin/login
X-Internal-Token: {서비스 토큰}
```

```json
{
  "loginId": "kachi-ops",
  "password": "..."
}
```

응답의 `data`에는 `accessToken`, `accessTokenExpiresAt`, `refreshToken`, `refreshTokenExpiresAt`이 온다. 로그인할 때 refresh token을 저장하므로 Redis가 떠 있어야 한다.

- 아이디나 비밀번호가 맞지 않으면 `401 ADMIN_LOGIN_FAILED`다.
- 이어서 실패해 [로그인이 거부된 동안](../docs/도메인모델-user.md)에는 맞는 비밀번호에도 같은 401로 답한다.

관리자의 토큰 재발급과 로그아웃:

```http
POST /api/v1/internal/auth/admin/token/refresh
POST /api/v1/internal/auth/admin/logout
X-Internal-Token: {서비스 토큰}
```

```json
{
  "refreshToken": "..."
}
```

재발급 응답의 `data`에는 새로 발급한 `accessToken`, `accessTokenExpiresAt`, `refreshToken`과 처음 로그인할 때 정한 `refreshTokenExpiresAt`이 온다. 관리자의 refresh token은 이 두 API로만 재발급하고 폐기한다. 사용자의 로그아웃 API는 관리자의 토큰에도 200으로 답하지만 폐기하지 않는다.

로컬에서는 스크립트로 관리자의 access token을 받는다(`jq` 필요). `KACHI_ADMIN_LOGIN_ID`, `KACHI_ADMIN_PASSWORD`, `KACHI_SERVICE_TOKEN_GATEWAY`를 셸, `.env.local`, `.env` 순서로 찾는다.

```sh
TOKEN="$(./scripts/admin-token.sh)"
```

활성 키워드 조회 — collector-service·ai-service가 호출한다:

```http
GET /api/v1/internal/keywords/active
X-Internal-Token: {서비스 토큰}
```

```json
{
  "success": true,
  "data": [{ "keywordId": "…", "canonicalKey": "space-x", "displayName": "SPACE-X", "name": "space-x" }],
  "error": null
}
```

enabled 구독이 하나 이상인 canonical 키워드를 `canonicalKey` 순으로 돌려준다. `name`은 `canonicalKey`와 같은 값이다 —
소비자는 `name`만 읽고 그 문자열로 수집·요약·라우팅을 이어가므로 정규화는 이 서비스 한 곳에서만 한다.

구독 수신자 조회 — notification-routing이 여러 키워드의 수신자를 사용자 단위 페이지로 물을 때 호출한다:

```http
POST /api/v1/internal/subscriptions/recipients/search
X-Internal-Token: {서비스 토큰}
```

```json
{ "keywords": ["nvidia", "tsmc"], "cursor": null, "limit": 100 }
```

```json
{
  "success": true,
  "data": {
    "keywords": [{ "canonicalKey": "nvidia", "displayName": "NVIDIA" }],
    "recipients": [{ "userId": "…", "channel": "SLACK", "keywordIndexes": [0] }],
    "nextCursor": "…"
  },
  "error": null
}
```

요청 키워드는 정규화한 뒤 중복을 없애고, 존재하는 키워드만 `canonicalKey` 오름차순으로 `keywords`에 담는다.
없는 키워드만 주면 `keywords`·`recipients`가 빈 배열이고 `nextCursor`는 `null`이다.

수신자 항목은 `(userId, channel)` 하나이고 `userId`, `channel` 순으로 담는다.
`userId`가 수신자 식별자(recipientId)이며 주소는 싣지 않는다.
enabled 구독의 채널 중 그 사용자의 `ACTIVE` 바인딩이 있는 채널만 항목이 된다.
`keywordIndexes`는 그 채널로 구독한 키워드의 `keywords` 배열 위치를 오름차순으로 가리킨다.

`limit`은 사용자 수이고 한 사용자의 항목은 모두 한 페이지에 들어간다.
`cursor`에는 앞 페이지의 `nextCursor`를 보내고, `nextCursor`가 `null`이면 마지막 페이지다.
페이지를 나눠 읽는 동안 `cursor` 앞쪽의 사용자가 새로 구독하면 그 조회에는 나오지 않는다.
페이지의 사용자가 모두 `ACTIVE` 바인딩이 없으면 `recipients`가 비어 있어도 `nextCursor`가 있다.
`userId` 순서는 UUID 16바이트의 부호 없는 바이트 순이다.

다음 요청은 `400 INVALID_REQUEST`다.

- `keywords`가 0개이거나 100개를 넘거나 null·blank 원소가 있다.
- `limit`이 1~100을 벗어난다. 생략하면 100이다.
- `cursor`가 UUID 형식이 아니다.
- 정규화하면 빈 값이 되거나 100자를 넘는 키워드가 있다.

역할별 수신자 조회 — notification-routing이 키워드 격리 이벤트의 수신자를 물을 때 호출한다:

```http
GET /api/v1/internal/users?role=ADMIN
X-Internal-Token: {서비스 토큰}
```

```json
{
  "success": true,
  "data": [{ "userId": "…", "channels": ["SLACK", "TELEGRAM"] }],
  "error": null
}
```

`userId`는 관리자의 식별자이고, `channels`는 `ACTIVE` 바인딩이 있는 채널이다.
관리자가 없거나 `ACTIVE` 바인딩이 하나도 없으면 `data`가 빈 목록이다. `role`이 `ADMIN`이 아니면 400이다.

수신 주소 조회 — notification-worker가 발송 직전에 호출한다:

```http
GET /api/v1/internal/users/{userId}/channel-bindings/{channel}
X-Internal-Token: {서비스 토큰}
```

```json
{
  "success": true,
  "data": { "channel": "SLACK", "status": "ACTIVE", "address": "https://hooks.slack.com/services/…" },
  "error": null
}
```

`ACTIVE`면 복호화한 평문 주소가 오고, `PENDING`·`REVOKED`면 `address`가 `null`이다(worker는 그 알림을 SUPPRESSED로 끝낸다).
그 사용자에게 그 채널의 바인딩이 없으면 `404 CHANNEL_BINDING_NOT_FOUND`, `userId`가 UUID 형식이 아니거나 `channel`이 모르는 값이면 400이다.

Telegram 연결 완료 — 봇 수신기가 `/start <token>`을 받았을 때 호출한다:

```http
POST /api/v1/internal/channel-bindings/telegram/link
X-Internal-Token: {서비스 토큰}
```

```json
{ "token": "…", "chatId": "123456789" }
```

204를 돌려주고 바인딩이 `ACTIVE`가 된다. 토큰이 없거나 만료됐으면 `400 LINK_TOKEN_INVALID`다.

## OAuth2 로그인

OAuth2 로그인은 Spring Security OAuth2 Client 흐름을 사용한다.

```text
GET /oauth2/authorization/{registrationId}
  -> provider 인증
  -> /login/oauth2/code/{registrationId}
  -> 내부 사용자 조회/등록
  -> 로그인 코드 발급
  -> {kachi.oauth2.gateway-url}/login/callback?code={로그인 코드} 로 redirect
```

지원 provider:

- `google`
- `kakao`
- `naver`

provider가 확인하지 않은 이메일로는 새로 가입할 수 없다. Naver는 확인 여부를 알려 주지 않아 `@naver.com` 이메일만 받는다.

브라우저는 gateway를 거쳐 로그인한다. 로그인 코드를 토큰으로 바꾸는 API는 위의 Internal에 있다.

`/login/oauth2/code/{registrationId}` 요청에는 `X-Login-Browser-Key-Hash` header가 있어야 한다. 값은 코드를 교환할 때 `browserKey`로 보낼 난수의 SHA-256을 padding 없는 base64url로 적은 것이다. header가 없거나 형식이 틀리면 `login_failed`로 실패한다. gateway가 이 header를 붙인다.

실패하면 `/login/callback`에 `code` 대신 `error`로 사유를 보낸다.

| `error` | 뜻 |
| --- | --- |
| `cancelled` | provider의 화면에서 로그인이나 동의를 취소함 |
| `email_in_use` | 다른 방법으로 가입한 사용자가 이미 쓰는 이메일 |
| `email_unverified` | provider가 확인하지 않은 이메일 |
| `login_failed` | 그 밖의 실패 |

## 인증 정책

| 토큰 | 기본 TTL | 저장소 | 용도 |
| --- | --- | --- | --- |
| Access Token | 15분 | 저장하지 않음 | API 요청 인증 |
| Refresh Token | 사용자는 14일, 관리자는 로그인한 지 12시간까지 | Redis | access token 재발급 |

토큰은 RS256으로 서명한다. header에 `kid`, claim에 `iss`(`kachi-user-service`), `aud`(`kachi-api`), `jti`, `sub`, `type`을 넣고, access token에는 `role`도 넣는다. `role`은 소셜 로그인이면 `USER`, 관리자 로그인이면 `ADMIN`이다.
Refresh token은 Redis에 저장되며, 재발급 시 기존 token을 폐기하고 새 token으로 회전한다.

## 저장소

`user-service`는 MySQL과 Redis를 사용한다.

MySQL:

- `users`
- `admins` (관리자의 로그인 아이디, 비밀번호의 해시, 로그인 정보의 버전, 로그인 시도 횟수. 한 행만 저장)
- `keywords` (canonical)
- `subscriptions`, `subscription_channels`
- `channel_bindings` (주소는 AES-256-GCM 암호문, `key_version`으로 키 교체 대비)
- `withdrawn_users` (탈퇴한 사용자의 id와 탈퇴 일시. 미사용)
- `kakao_unlink_requests` (카카오 연결 해제를 기다리는 회원번호. 미사용)

Redis:

- `refresh_token:{userId}:{jti}`
- `refresh_token:admin:{adminId}:{jti}` (관리자의 refresh token과 로그인 정보의 버전)
- `login_code:{code}` (소셜 로그인 결과를 gateway에 넘기는 일회용 코드)

Schema 변경은 Flyway migration으로 관리하고, JPA `ddl-auto`는 `validate`로 둔다.

## 설정

| 키 | 환경변수 | 뜻 |
| --- | --- | --- |
| `kachi.user.binding.encryption-key` | `KACHI_USER_BINDING_KEY` | 바인딩 주소 암호화 키. base64로 표기한 32바이트 |
| `spring.datasource.password` | `MYSQL_PASSWORD` | local 프로필의 MySQL 비밀번호 |
| `spring.data.redis.password` | `USER_SERVICE_REDIS_PASSWORD` | local 프로필의 Redis 계정 `user-service`의 비밀번호 |
| `kachi.user.binding.link-token-ttl` | - | Telegram 연결 링크 만료. 기본 `10m` |
| `kachi.user.telegram.bot-username` | `KACHI_USER_TELEGRAM_BOT_USERNAME` | 연결 링크 `https://t.me/{bot}?start=`의 봇 계정명 |
| `kachi.user.kakao-unlink.admin-key` | `KAKAO_ADMIN_KEY` | 카카오 서비스 앱의 어드민 키. 비어 있으면 기동하지 않는다 |
| `kachi.user.kakao-unlink.base-url` | - | 카카오 API 주소. 기본 `https://kapi.kakao.com` |
| `kachi.user.kakao-unlink.connect-timeout` | - | 카카오에 연결할 때의 제한 시간. 기본 `3s` |
| `kachi.user.kakao-unlink.read-timeout` | - | 카카오의 응답을 기다리는 제한 시간. 기본 `5s` |
| `kachi.jwt.private-key` | `KACHI_JWT_PRIVATE_KEY` | 토큰을 서명하는 RSA 개인 키(2048비트 이상). PKCS#8 DER을 base64로 표기 |
| `kachi.jwt.additional-public-keys` | `KACHI_JWT_ADDITIONAL_PUBLIC_KEYS` | 서명 키를 바꾸는 동안 함께 쓸 공개 키. SubjectPublicKeyInfo DER을 base64로 표기하고 쉼표로 이어 둘까지 |
| `kachi.admin.login-id` | `KACHI_ADMIN_LOGIN_ID` | 관리자의 로그인 아이디. 영문자, 숫자, `.`, `_`, `-`로 50자 이하. 대소문자는 구분하지 않는다 |
| `kachi.admin.password` | `KACHI_ADMIN_PASSWORD` | 관리자의 비밀번호. 15자 이상, UTF-8로 72바이트 이하 |
| `kachi.service-token-hashes.{collector,ai,routing,worker,gateway}` | `KACHI_SERVICE_TOKEN_HASH_{COLLECTOR,AI,ROUTING,WORKER,GATEWAY}` | 호출자의 서비스 토큰을 SHA-256으로 계산한 16진수 해시. 쉼표로 이어 둘까지이고 비우면 기동하지 않는다 |
| `kachi.service-token-hashes.telegram-binding` | `KACHI_SERVICE_TOKEN_HASH_TELEGRAM_BINDING` | Telegram 봇 수신기의 해시. 비우면 Telegram 연결 API의 요청을 모두 거부한다 |
| `kachi.oauth2.cookie-secret` | `KACHI_OAUTH2_COOKIE_SECRET` | 소셜 로그인 쿠키를 서명하는 키. base64로 표기한 32바이트 이상 |
| `kachi.oauth2.gateway-url` | `KACHI_GATEWAY_PUBLIC_URL` | 브라우저가 접속하는 gateway의 주소. 경로 없이 `https://`로 적고, `http://`는 `localhost`만 쓸 수 있다(local 프로필의 기본값 `http://localhost:8088`) |
| `kachi.user.seed.subscriber-addresses.{slack,discord,telegram}` | `KACHI_SUBSCRIBER_SLACK_WEBHOOK_URL`, `KACHI_SUBSCRIBER_DISCORD_WEBHOOK_URL`, `KACHI_SUBSCRIBER_TELEGRAM_CHAT_ID` | local 프로필에서 시드 구독자(`subscriber@kachi.local`)에게 심는 채널 주소. 비운 채널에는 바인딩과 구독을 심지 않는다 |
| `kachi.user.seed.admin-addresses.{slack,discord,telegram}` | `KACHI_ADMIN_SLACK_WEBHOOK_URL`, `KACHI_ADMIN_DISCORD_WEBHOOK_URL`, `KACHI_ADMIN_TELEGRAM_CHAT_ID` | local 프로필에서 관리자에게 심는 채널 주소. 비운 채널에는 바인딩을 심지 않는다 |

비밀번호와 암호화 키를 만드는 명령은 `.env.example`에 있다.

### 관리자 계정

기동할 때 관리자를 설정에 맞춘다. 관리자가 없으면 만들고, 로그인 아이디나 비밀번호가 저장된 것과 다르면 설정의 값으로 바꾼다. 바꿔도 관리자의 식별자와 채널 주소는 그대로이고, 그 전에 발급한 refresh token으로는 재발급할 수 없다. 로그인 아이디나 비밀번호가 비어 있거나 형식에 맞지 않으면 기동하지 않는다.

설정은 user-service를 모두 내린 뒤 바꾼다. 설정이 다른 인스턴스가 함께 떠 있으면 나중에 뜬 인스턴스의 값이 저장된다.

### 비밀번호와 암호화 키 교체

`.env.local`의 값을 바꾼 뒤 repository root에서 실행한다.

1. `./scripts/cycle.sh stop`
2. 바꾼 키의 명령을 실행한다.

   | 바꾼 키 | 명령 |
   | --- | --- |
   | `MYSQL_ROOT_PASSWORD`, `MYSQL_PASSWORD` | `./scripts/infra.sh mysql passwd`. 지금의 root 비밀번호를 입력한다(설정한 적이 없으면 `root`) |
   | `KACHI_USER_BINDING_KEY` | 옛 키로 암호화한 수신 주소를 지우는 아래 명령 |
   | `REDIS_PASSWORD`, `GATEWAY_REDIS_PASSWORD`, `USER_SERVICE_REDIS_PASSWORD`, `NOTIFICATION_SERVICE_REDIS_PASSWORD`, `NOTIFICATION_WORKER_REDIS_PASSWORD` | 없음 |

   ```sh
   ./scripts/infra.sh mysql start
   docker exec kachi-mysql sh -c \
     'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "DELETE FROM channel_bindings WHERE address_ciphertext IS NOT NULL"'
   ```

3. `./scripts/cycle.sh start`

수신 주소를 지우면 시드 구독자와 관리자의 바인딩은 기동할 때 `KACHI_SUBSCRIBER_*`와 `KACHI_ADMIN_*`의 주소로 다시 만들어진다. 그 밖의 사용자는 채널을 다시 연결해야 한다.

### 토큰 서명 키 교체

키를 바꿔도 사용자가 다시 로그인하지 않게, 새 공개 키를 먼저 제공한 뒤 새 키로 서명한다. 단계마다 user-service 인스턴스를 모두 다시 띄운 뒤 다음으로 넘어간다.

| 단계 | `KACHI_JWT_PRIVATE_KEY` | `KACHI_JWT_ADDITIONAL_PUBLIC_KEYS` |
| --- | --- | --- |
| 1. 새 공개 키 제공 | 옛 키 | 새 공개 키 |
| 2. 새 키로 서명 | 새 키 | 옛 공개 키 |
| 3. 2단계에서 14일이 지난 뒤 | 새 키 | 비움 |

14일은 refresh token의 유효 시간이다. 개인 키가 샜으면 1, 2단계를 거치지 않고 바로 3단계의 값으로 바꾸고, 토큰을 확인하는 서비스도 다시 띄운다. 사용자는 다시 로그인한다.

토큰을 확인하는 서비스: notification-service, collector-service, story-service, ai-service

첫째 명령은 새 개인 키를 만들고, 둘째 명령은 표준 입력으로 받은 개인 키에서 공개 키를 만든다.

```sh
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A
openssl base64 -d -A | openssl pkey -inform DER -pubout -outform DER | openssl base64 -A
```

### 서비스 토큰 교체

호출하는 서비스가 401을 받지 않게, 새 해시를 먼저 받은 뒤 토큰을 바꾼다. 단계마다 그 단계에 적은 서비스의 인스턴스를 모두 다시 띄운 뒤 다음으로 넘어간다.

| 단계 | 바꾸는 값 | 다시 띄우는 서비스 |
| --- | --- | --- |
| 1. 새 해시 추가 | `KACHI_SERVICE_TOKEN_HASH_<호출자>`에 옛 해시와 새 해시를 쉼표로 이어 적음 | user-service |
| 2. 새 토큰으로 호출 | `KACHI_SERVICE_TOKEN_<호출자>`에 새 토큰 | 호출하는 서비스 |
| 3. 옛 해시 삭제 | `KACHI_SERVICE_TOKEN_HASH_<호출자>`에 새 해시만 | user-service |

토큰이 샜으면 1단계를 거치지 않고 2, 3단계의 값을 함께 넣는다. 호출하는 서비스를 멈추고, user-service를 다시 띄운 뒤, 호출하는 서비스를 띄운다.

토큰과 해시를 만드는 명령:

```sh
token="$(openssl rand -hex 32)"
echo "$token"
printf %s "$token" | openssl dgst -sha256 -r | cut -d ' ' -f 1
```

## 실행

아래 명령은 repository root에서 실행한다.

로컬 인프라 실행:

```sh
./scripts/infra.sh user start
```

실행:

```sh
./scripts/app.sh user-service start
```

종료 신호를 받으면 새 요청을 받지 않고, 처리 중인 요청이 끝나기를 30초까지 기다린다.

Health check:

```sh
curl "http://localhost:8080/actuator/health"
```

테스트:

```sh
./gradlew :user-service:test
```
