# 078. 로그인 토큰은 gateway가 세션에 보관

> 미구현. 이슈 #317. 지금 동작은 user-service/README.md

## 배경

소셜 로그인에 성공하면 access token과 refresh token이 브라우저로 간다(ADR 006). 화면의 스크립트가 토큰을 읽을 수 있어, 악성 스크립트가 한 번 실행되면 14일 동안 쓸 수 있는 refresh token까지 나간다. 화면이 부를 API는 user-service와 notification-service에 나뉘어 있어, 브라우저가 직접 부르려면 서비스마다 다른 출처의 요청을 허용해야 한다.

## 결정

- 브라우저의 요청은 새 모듈 `gateway`가 받아 서비스로 전달한다. gateway는 토큰을 세션에 보관하고 브라우저에는 토큰을 주지 않는다. 서비스에는 세션을 두지 않는다(ADR 004).
- gateway는 세션의 access token을 `Authorization` 헤더에 넣어 전달한다. 서비스가 토큰을 직접 확인하는 것은 그대로다(ADR 069).
- 세션은 Redis에 저장해 모든 gateway 인스턴스가 함께 쓴다.
- Redis 계정은 서비스마다 나누고, 세션은 gateway의 계정만 읽을 수 있게 한다. 다른 서비스의 Redis 비밀번호가 새도 토큰이 나가지 않는다.
- 사용자의 세션은 refresh token과 수명이 같다. 14일 동안 쓰지 않으면 끝나고, refresh token을 더 쓸 수 없으면 gateway가 세션을 지운다. refresh token이 없는 관리자의 세션(ADR 070)은 access token과 함께 끝난다.
- 토큰 재발급은 세션마다 한 번에 하나만 한다. refresh token은 한 번만 쓸 수 있어(ADR 004), 겹친 요청이 저마다 재발급하면 하나만 성공하고 나머지는 로그인이 풀린다.
- 세션 쿠키에는 `Secure`, `HttpOnly`, `SameSite=Strict`를 모두 켠다.
- 쓰기 요청은 Spring Security의 CSRF token을 함께 보내야 한다. `SameSite`는 같은 사이트의 다른 출처를 막지 못한다.
  - 예: `localhost:3000`의 Grafana 화면이 `localhost`의 gateway로 보내는 요청
- 서비스로는 정해 둔 경로와 method만 전달하고, 화면 파일과 화면 주소가 아닌 나머지는 404로 답한다. `/internal/**`와 `/actuator/**`는 열지 않는다. `/admin/**`와 관리자 로그인은 관리자 웹을 만들 때 연다.

## 접근 방식 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| gateway가 Redis의 세션에 보관(고름) | 스크립트가 토큰을 읽을 수 없다. 세션을 지우면 그 브라우저의 접속이 바로 끊긴다. 경로 제한과 위조 요청 방어를 한 곳에서 한다 | 배포할 모듈이 하나 늘고, gateway나 Redis가 멈추면 화면 전체를 쓸 수 없다 |
| gateway가 토큰을 암호화해 쿠키에 저장(반려) | 세션 저장소가 없다 | 서버가 세션을 지워 바로 끊을 수 없다. 겹친 재발급을 하나로 묶으려면 공유 저장소가 다시 필요하다 |
| user-service가 토큰을 `HttpOnly` 쿠키로 줌(반려) | 새 모듈이 없다 | 쿠키 읽기와 위조 요청 방어를 서비스마다 넣는다. 로그아웃해도 이미 준 access token은 최대 15분 쓸 수 있다 |
| 브라우저가 토큰을 가짐(반려) | 서버에서 할 일이 가장 적다 | 스크립트가 토큰을 읽을 수 있다 |

[RFC 10017](https://www.rfc-editor.org/rfc/rfc10017.html)은 개인정보를 다루는 앱에 이 구조를 권한다("strongly recommended for business applications, sensitive applications, and applications that handle personal data"). 같은 문서는 서버에 두는 세션을 작은 규모에만 권하는데, 인스턴스끼리 세션을 복제하거나 한 인스턴스로 요청을 고정해야 한다는 이유다. 세션을 Redis에 두면 둘 다 필요 없다.

gateway는 Spring Cloud Gateway의 Servlet 방식으로 만든다. user-service와 같은 Spring Security 설정 방식을 쓰고, 세션과 CSRF 방어를 직접 만들지 않아도 된다.

## 결과

- gateway는 두 대 이상 띄운다.
- Redis에 refresh token의 원문이 저장된다. 세션 식별자도 원문이라 Redis를 읽을 수 있으면 그 사용자로 접속할 수 있으므로, 토큰만 암호화하지 않는다. 식별자를 해시로 저장하면 막을 수 있지만 Spring Session의 저장소를 직접 만들어야 한다.
- 재발급 응답을 받지 못하거나, 받은 토큰을 저장하기 전에 gateway나 Redis가 멈추면 그 사용자는 다시 로그인해야 한다.
- 악성 스크립트는 토큰을 가져가지 못해도 화면이 열려 있는 동안 그 사용자로 요청을 보낼 수 있다.
- 서비스에는 모든 요청이 gateway의 주소에서 온 것으로 보인다. 주소별로 요청 수를 제한하려면 gateway에서 한다.
- Safari는 HTTPS가 아니면 `localhost`에서도 `Secure` 쿠키를 저장하지 않는다. HTTPS가 없는 로컬에서는 Safari로 로그인할 수 없다.
