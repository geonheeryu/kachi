# 069. 운영 API는 /admin 아래에 두고 서비스마다 관리자 토큰을 확인

> 미구현. 이슈 #260. 지금 동작은 docs/포트-구성.md

## 배경

운영 API는 notification-service에서 `/admin/**`, collector·story·ai에서 `/internal/**`에 있다. 어느 것도 호출자를 확인하지 않는다. `/internal/**`에는 서비스끼리 부르는 API도 있어, 사람과 서비스를 경로로 구분할 수 없다. 이 결정은 ADR 020(격리 해제), 022(outbox), 030(LLM 모델), 033(story), 034(story 요약)의 `/internal/...` 운영 경로를 대체한다.

## 결정

- 사람이 부르는 API는 `/api/v1/admin/**`, 서비스가 부르는 API는 `/api/v1/internal/**`에 둔다. 옮긴 API의 옛 경로는 남기지 않는다.
- `POST /api/v1/notifications`는 경로를 바꾸지 않고 서비스 토큰으로 막는다(ADR 068).
- 운영 API를 가진 서비스가 저마다 access token의 서명과 `ADMIN` 역할을 확인한다(ADR 067).
- 운영 API를 가진 네 서비스는 허락한다고 적지 않은 경로를 모두 거부한다. 토큰 없이 여는 것은 상태 확인과 지표뿐이다(ADR 007, 052).
- 토큰의 종류와 역할을 확인하는 코드는 서비스마다 둔다. 도메인이 다른 서비스가 함께 쓰는 모듈은 계약 모듈뿐이다.

## 접근 방식 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| 서비스마다 확인(고름) | 앞단을 거치지 않고 서비스에 직접 접속해도 막힌다. 새로 만든 API도 기본으로 막힌다 | 서비스 넷에 Spring Security가 는다 |
| gateway에서만 확인(반려) | 한 곳에만 넣는다 | 같은 네트워크에서 서비스에 직접 접속하면 모두 열린다 |
| 관리자 기능을 별도 서비스로 분리(반려) | 관리자용 배포와 인증을 한 곳에 모은다(ADR 012가 뒤로 미룬 안) | 네 서비스의 DB와 도메인 규칙을 새 서비스가 함께 쓰거나, 네 서비스에 관리자용 내부 API가 다시 필요하다 |
| WebFilter를 직접 작성(반려) | 의존성이 늘지 않는다 | 서명, 만료, 발급자 확인과 키 교체를 서비스마다 직접 만들고 지켜야 한다 |

OWASP는 내부 호출을 포함해 서비스마다 확인하라고 권한다("Each service must enforce access to its protected operations, including internal calls", [Microservices Security](https://cheatsheetseries.owasp.org/cheatsheets/Microservices_Security_Cheat_Sheet.html)).

## 결과

- 운영 API를 직접 부르려면 관리자로 로그인해 access token을 받아야 하고(ADR 070), 토큰은 15분 뒤 만료된다.
