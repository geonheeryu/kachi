# 086. 관리자 화면은 사용자 화면과 다른 host에서 제공

> 미구현. 이슈 #380. 지금 동작은 docs/포트-구성.md

## 배경

관리자 웹은 모든 사용자의 알림을 조회하고 다시 보낸다. 사용자 화면과 관리자 화면은 같은 gateway를 거치고(ADR 078), 화면 파일도 gateway가 준다(ADR 081). 두 화면이 같은 host에 있으면 브라우저는 둘을 한 출처로 다룬다. 사용자 화면에서 실행된 악성 스크립트가 관리자 화면의 권한까지 쓸 수 있다.

## 결정

- 관리자 화면과 관리자 API는 사용자 화면과 다른 host에서 연다.
  - 예: 로컬은 `http://admin.localhost:8088`, 배포는 `https://admin.<도메인>`
- gateway 하나가 요청의 host로 둘을 나눈다. 한 host에서 다른 host의 화면과 경로를 열지 않고, 둘 가운데 어느 것도 아닌 host는 거부한다.
- 관리자 세션은 관리자 host에서만 쓴다. 쿠키와 세션을 사용자의 것과 나누고, 로그인에 성공하면 세션 식별자를 새로 만든다.
- 관리자 host는 다른 출처의 요청을 허용하지 않는다.
- 관리자 화면은 `web/` 안에서 사용자 화면과 따로 빌드한다. 사용자에게 주는 파일에 관리자 화면의 코드가 들어가지 않는다.

## 접근 방식 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| 다른 host, 같은 gateway(고름) | 사용자 화면에서 실행된 스크립트가 관리자 세션을 쓸 수 없다. 세션, 경로 제한, 요청 전달의 코드를 함께 쓴다 | 배포할 때 도메인과 인증서가 하나씩 더 필요하다. gateway가 멈추면 두 화면이 함께 멈춘다 |
| 같은 host의 `/admin`(반려) | 주소와 인증서가 하나다 | 쿠키의 경로를 나눠도 사용자 화면의 스크립트가 관리자 API를 부를 수 있다 |
| 관리자용 gateway를 따로 배포(반려) | 장애와 배포가 완전히 나뉜다. 관리자용은 내부 네트워크에만 열 수 있다 | 같은 모듈을 두 설정으로 배포하고 지켜야 한다. host로 나눈 뒤에도 옮길 수 있다 |

OWASP는 보안 수준이 다른 웹 앱을 같은 host에 두지 않도록 권한다("it is highly recommended not to run different web applications (especially from different security levels or scopes) on the same host", [Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)).

## 결과

- `<도메인>`과 `admin.<도메인>`은 브라우저에게 같은 사이트다. `SameSite`가 두 화면 사이의 요청을 막지 못하므로 관리자 API에도 CSRF token이 필요하다.
- 같은 OWASP 문서는 보안 수준이 다른 앱을 같은 도메인에 두는 것도 권하지 않는다. 한 host가 도메인 전체에 쿠키를 심어 다른 앱의 세션을 바꿀 수 있기 때문인데, `__Host-`로 시작하는 쿠키 이름이 이를 막는다(ADR 078). 다른 이름의 쿠키를 심어 관리자 화면을 열지 못하게 하는 것은 막지 못한다.
- 로컬의 `admin.localhost`는 Chrome에서만 확인했다. 이 주소를 스스로 풀지 못하는 브라우저와 도구는 hosts 파일에 적어야 한다.
