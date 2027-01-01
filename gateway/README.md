# gateway

화면 파일을 주고, 브라우저의 로그인 세션을 맡고, 정해 둔 경로와 method만 서비스로 전달한다. 토큰은 Redis의 세션에만 두고 브라우저에는 세션 쿠키만 준다.

## 로그인 흐름

```text
브라우저 -> GET /oauth2/authorization/{provider} -> user-service -> provider의 로그인 화면
브라우저 -> GET /login/oauth2/code/{provider}    -> user-service (난수의 해시를 함께 보냄)
                                                 -> 난수 쿠키를 받고 /login/callback?code=...로 이동
브라우저 -> GET /login/callback -> 코드와 난수를 토큰으로 교환 -> 세션 쿠키를 받고 /로 이동
```

로그인한 브라우저가 소셜 로그인을 다시 시작하면 이전 세션을 지우고 refresh token을 폐기한다. 로그인에 실패하면 `/login?error=<사유>`로 보낸다. 사유의 목록은 [user-service README](../user-service/README.md)에 있다.

## gateway가 답하는 경로

| 경로 | 하는 일 |
| --- | --- |
| `GET /`, `/login`, `/channels`, `/received`, `/me` | [web](../web/README.md)의 화면을 줌 |
| `GET /assets/**`, `/favicon.svg` | 화면이 쓰는 파일을 줌 |
| `GET /login/callback` | 로그인 코드를 토큰으로 바꾸고 세션을 만듦 |
| `GET /csrf` | 쓰기 요청에 넣을 CSRF token의 header 이름과 값을 줌 |
| `POST /logout` | refresh token을 폐기하고 세션을 지움. 응답은 204 |

`GET`, `HEAD`, `OPTIONS`, `TRACE`가 아닌 모든 요청에는 CSRF token이 필요하다.

## 전달하는 경로

| 경로 | method | 서비스 |
| --- | --- | --- |
| `/api/v1/me` | GET, DELETE | user-service |
| `/api/v1/me/keywords` | GET, POST | user-service |
| `/api/v1/me/keywords/{id}` | PATCH, DELETE | user-service |
| `/api/v1/me/channel-bindings` | GET | user-service |
| `/api/v1/me/channel-bindings/{SLACK, DISCORD}` | PUT, DELETE | user-service |
| `/api/v1/me/notifications` | GET | notification-service |
| `/oauth2/authorization/{google, kakao, naver}` | GET | user-service |
| `/login/oauth2/code/{google, kakao, naver}` | GET | user-service |

목록에 없는 요청은 전달하지 않는다. `/api/v1/me`로 시작하는 경로에는 로그인 세션이 필요하고, gateway가 세션의 access token을 넣어 전달한다. 탈퇴(`DELETE /api/v1/me`)에 성공하면 그 브라우저의 세션을 지운다.

## 토큰 재발급

access token이 끝나기 전에 refresh token으로 새 토큰을 받아 세션에 저장한다. user-service가 refresh token을 거절하면 세션을 지우고 401 `LOGIN_REQUIRED`로 답한다. 다른 브라우저에서 탈퇴한 사용자의 세션도 이때 지워진다. 로그인한 지 30일이 된 세션도 쓰고 있더라도 지우고 401 `LOGIN_REQUIRED`로 답한다.

## gateway의 오류 응답

| 상황 | 상태 | `error.code` |
| --- | --- | --- |
| 세션이 없거나 끝남 | 401 | `LOGIN_REQUIRED` |
| CSRF token이 없거나 다름 | 403 | `INVALID_CSRF_TOKEN` |
| Redis에서 세션을 읽거나 저장하지 못함 | 503 | `SESSION_UNAVAILABLE` |
| 서비스에 연결하지 못했거나, 거절이 아닌 까닭으로 토큰을 재발급하지 못함 | 502 | `UPSTREAM_UNAVAILABLE` |
| 서비스의 응답이나 토큰 재발급이 제한 시간 안에 끝나지 않음 | 504 | `UPSTREAM_UNAVAILABLE` |

## 설정

| 키 | 뜻 |
| --- | --- |
| `kachi.gateway.user-service-url` | 경로가 없는 user-service의 주소. `KACHI_USER_SERVICE_BASE_URL`로 넣고, local 프로파일의 기본값은 `http://localhost:8080` |
| `kachi.gateway.notification-service-url` | 경로가 없는 notification-service의 주소. `KACHI_NOTIFICATION_SERVICE_BASE_URL`로 넣고, local 프로파일의 기본값은 `http://localhost:8084` |
| `kachi.gateway.service-token` | user-service의 internal 인증 API를 부르는 서비스 토큰. `KACHI_SERVICE_TOKEN_GATEWAY`로 넣고, 비어 있으면 기동하지 않는다 |
| `spring.data.redis.*` | 세션을 저장하는 Redis의 접속 정보. local 프로파일은 계정 `gateway`의 비밀번호를 `GATEWAY_REDIS_PASSWORD`로 넣는다 |
| `spring.data.redis.connect-timeout`, `spring.data.redis.timeout` | Redis에 연결하고 답을 기다리는 제한 시간 |
| `spring.session.timeout` | 쓰지 않는 세션을 지우는 시간 |
| `spring.http.clients.connect-timeout` | 서비스에 연결하는 제한 시간 |
| `spring.http.clients.read-timeout` | 서비스의 응답을 기다리는 제한 시간 |

브라우저의 요청은 `8088`, `/actuator`는 `8089`로 받는다.

## 실행

`.env.local`에 `KACHI_SERVICE_TOKEN_GATEWAY`와 `GATEWAY_REDIS_PASSWORD`가 있어야 한다. 넣는 명령은 [user-intervention.md](../docs/user-intervention.md) 1번에 있다. 빌드할 때 화면도 만들어 Node.js가 필요하다([user-intervention.md](../docs/user-intervention.md) 10번).

```bash
./scripts/infra.sh redis start
./scripts/app.sh user-service start
./scripts/app.sh gateway start
```

user-service에 필요한 것은 [user-service README](../user-service/README.md)에 있다. 받은 알림을 조회하려면 [notification-service](../docs/README-notification.md)도 띄운다.
