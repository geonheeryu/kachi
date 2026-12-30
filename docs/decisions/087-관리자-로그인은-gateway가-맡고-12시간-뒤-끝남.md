# 087. 관리자 로그인은 gateway가 맡고 12시간 뒤 끝남

> 미구현. 이슈 #380. 지금 동작은 user-service/README.md

## 배경

ADR 070은 누구나 부를 수 있는 `POST /api/v1/auth/admin/login`이 15분짜리 access token만 돌려주게 했고, ADR 078은 관리자의 세션을 그 토큰과 함께 끝내게 했다. 관리자 웹에서는 쓰고 있어도 15분마다 비밀번호를 다시 넣어야 한다. 관리자가 화면으로 로그인하면 이 API를 부르는 것은 gateway뿐이라, 인증 없이 열어 둘 까닭도 없다.

이 결정은 ADR 070의 "로그인" 절에서 로그인 API의 경로와 access token만 돌려준다는 부분을, ADR 078의 "결정" 절에서 refresh token이 없는 관리자의 세션에 관한 부분을 대체한다.

## 결정

- 관리자 로그인, 재발급, 로그아웃은 gateway만 부르는 internal API로 둔다. 누구나 부르는 로그인 API는 만들지 않는다.
  - 예: `POST /api/v1/internal/auth/admin/login`
- 관리자에게도 refresh token을 발급한다. 관리자의 refresh token은 사용자의 것과 나눠 저장한다.
- 관리자의 로그인은 1시간 쓰지 않거나 로그인한 지 12시간이 지나면 끝난다. 12시간은 재발급해도 늘어나지 않는다.
- 설정의 로그인 아이디나 비밀번호를 바꾸면 이미 발급한 관리자의 refresh token을 모두 폐기한다.
- 관리자 로그인 요청의 수는 gateway가 제한한다. 이 제한 없이는 관리자 로그인을 브라우저에 열지 않는다.

## 접근 방식 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| 1시간 무사용, 전체 12시간(고름) | 하루 일을 로그인 한 번으로 한다 | 훔친 세션을 쓸 수 있는 시간이 15분에서 최대 12시간으로 늘어난다 |
| access token과 함께 15분 뒤 끝냄(반려, ADR 070) | 훔친 세션을 쓸 수 있는 시간이 가장 짧다. refresh token을 저장하지 않는다 | 쓰고 있어도 15분마다 비밀번호를 다시 넣는다. 재발송할 알림을 고르다가 끊긴다 |
| 사용자와 같은 14일 무사용(반려) | 사용자의 코드를 그대로 쓴다 | 모든 사용자의 알림을 다루는 계정에는 길다 |

NIST의 인증 지침은 두 번째 등급(AAL2)에 무사용 1시간 이하, 전체 24시간 이하를 권한다("A definite reauthentication overall timeout SHALL be established, which SHOULD be no more than 24 hours at AAL2. The inactivity timeout SHOULD be no more than 1 hour.", [SP 800-63B-4 2.2.3](https://pages.nist.gov/800-63-4/sp800-63b.html)). 관리자의 인증은 비밀번호 하나라 이 등급에 들지 않고, 시간만 이 등급의 권고 안에 둔다.

OWASP가 예로 드는 무사용 시간은 위험이 낮은 앱도 15~30분이다([Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)). 이보다 길게 둔다. 짧게 하면 다른 일을 하다 돌아올 때마다 비밀번호를 넣는다.

## 결과

- 아이디나 비밀번호를 바꿔도 이미 발급한 access token은 만료될 때까지 최대 15분 쓸 수 있다(ADR 067).
- 스크립트로 관리자 토큰을 받을 때도 gateway의 서비스 토큰이 필요하다.
- gateway가 멈추면 관리자도 로그인할 수 없다.
