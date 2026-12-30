# gateway

브라우저의 요청을 받아 정해 둔 경로와 method만 서비스로 전달한다. 목록에 없는 요청에는 404로 답한다.

## 전달하는 경로

| 경로 | method | 서비스 |
| --- | --- | --- |
| `/api/v1/me` | GET | user-service |
| `/api/v1/me/keywords` | GET, POST | user-service |
| `/api/v1/me/keywords/{id}` | PATCH, DELETE | user-service |
| `/api/v1/me/channel-bindings` | GET | user-service |
| `/api/v1/me/channel-bindings/{SLACK, DISCORD}` | PUT, DELETE | user-service |
| `/oauth2/authorization/{google, kakao, naver}` | GET | user-service |
| `/login/oauth2/code/{google, kakao, naver}` | GET | user-service |

소셜 로그인의 redirect 주소는 user-service의 주소다. gateway의 주소로 바꾸기 전까지 로그인 결과는 gateway로 돌아오지 않는다(계획, 미구현).

## 서비스가 답하지 않을 때

| 상황 | 상태 | `error.code` |
| --- | --- | --- |
| 연결하지 못함 | 502 | `UPSTREAM_UNAVAILABLE` |
| 제한 시간 안에 답하지 않음 | 504 | `UPSTREAM_UNAVAILABLE` |

## 설정

| 키 | 뜻 |
| --- | --- |
| `kachi.gateway.user-service-url` | 경로가 없는 user-service의 주소. `KACHI_USER_SERVICE_BASE_URL`로 넣고, local 프로파일의 기본값은 `http://localhost:8080` |
| `spring.http.clients.connect-timeout` | 서비스에 연결하는 제한 시간 |
| `spring.http.clients.read-timeout` | 서비스의 응답을 기다리는 제한 시간 |

브라우저의 요청은 `8088`, `/actuator`는 `8089`로 받는다.

## 실행

```bash
SPRING_PROFILES_ACTIVE=local ./gradlew :gateway:bootRun
```
