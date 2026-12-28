# 079. 로그인 결과는 한 번만 쓰는 코드로 gateway에 전달

> 미구현. 이슈 #317. 지금 동작은 user-service/README.md

## 배경

소셜 로그인과 사용자 등록, 토큰 발급은 user-service가 하고, 토큰은 gateway가 보관한다(ADR 078). 로그인이 끝나는 요청은 브라우저를 거치므로, 토큰을 브라우저에 보이지 않고 gateway로 넘길 방법이 필요하다. 이 결정은 ADR 006에서 로그인에 성공하면 바로 토큰을 발급한다는 부분과, 토큰을 콜백 주소의 fragment로 전달한다는 부분을 대체한다. ADR 006은 화면이 확정되면 전달 방식을 다시 결정하기로 했다.

## 결정

- user-service는 로그인에 성공하면 짧은 시간 안에 한 번만 쓸 수 있는 코드를 만들어 gateway의 콜백 주소로 보낸다. 토큰은 코드를 교환할 때 발급한다.
- 코드 교환, 토큰 재발급, 로그아웃 API는 `/internal/**`에 두고(ADR 069) gateway의 서비스 토큰으로만 부를 수 있게 한다(ADR 068).
- 코드는 로그인한 브라우저에서만 쓸 수 있다. gateway는 provider의 콜백을 user-service로 전달할 때 난수를 만들어 브라우저의 쿠키에 넣고, 난수의 해시를 함께 보낸다. 교환할 때는 난수를 보내고, user-service는 해시가 맞을 때만 토큰을 준다. 로그인을 시작한 브라우저인지는 user-service가 서명한 쿠키와 `state`로 확인한다(ADR 006). 이렇게 하지 않으면 공격자가 자기 코드로 다른 사람을 공격자의 계정에 로그인시켜, 그 사람의 채널이 공격자의 계정에 연결되게 할 수 있다.
- 난수 쿠키는 세션 쿠키와 나누고 `SameSite=Lax`로 둔다. 이름의 접두어는 세션 쿠키와 같다. provider에서 돌아오는 요청은 다른 사이트에서 시작돼 `Strict` 쿠키가 실리지 않는다.
- gateway는 코드를 교환할 때마다 세션을 새로 만든다.

## 접근 방식 비교

| 안 | 얻는 것 | 잃는 것 |
| --- | --- | --- |
| 한 번만 쓰는 코드(고름) | 토큰의 발급과 저장(ADR 004, 067)을 그대로 쓴다. 코드가 주소나 로그에 남아도 gateway의 서비스 토큰과 그 브라우저의 난수가 없으면 쓸 수 없다 | 코드의 저장소, 교환 API, 재발급을 직접 만들고 그 보안도 직접 지켜야 한다 |
| user-service를 OAuth authorization server로 만듦(반려) | 코드, 교환, 재발급을 표준과 Spring Security의 구현에 맡기고, gateway도 Spring이 주는 토큰 전달과 재발급을 그대로 쓴다. 다른 회사의 앱에도 로그인을 제공할 수 있다 | 토큰의 발급과 저장을 그 구현에 맞춰 다시 만들고, 세션이 없던 user-service에도 로그인 세션이 생긴다 |
| gateway가 provider와 직접 로그인(반려) | Spring Security의 OAuth2 로그인을 gateway에서 그대로 쓴다 | provider의 응답을 kachi 사용자로 바꾸는 규칙(ADR 006)이 gateway로 옮겨 가고, 그 결과로 토큰을 받는 API는 여전히 필요하다 |
| user-service가 응답 헤더에 토큰을 싣고 gateway가 떼어 냄(반려) | 저장소와 교환 API가 없다 | 떼어 내지 못한 경로가 하나라도 있으면 토큰이 브라우저로 나간다 |

authorization server로 만드는 안은 토큰을 받을 앱이 gateway 하나라서 고르지 않는다. [RFC 10017](https://www.rfc-editor.org/rfc/rfc10017.html)은 gateway가 OAuth의 authorization code grant를 쓰도록 요구하지만("the BFF MUST use the OAuth 2.0 Authorization Code grant") 이 결정은 그 규격을 따르지 않는다. 규격이 막는 코드의 재사용, 다른 앱의 교환, 다른 브라우저의 교환은 한 번만 쓰는 코드, 서비스 토큰, 난수로 막는다. 난수와 해시로 묶는 방법은 [PKCE](https://www.rfc-editor.org/rfc/rfc7636.html)에서 가져왔다. gateway가 아닌 앱에 로그인을 제공하게 되면 authorization server로 바꾸는 안을 다시 비교한다.

## 결과

- gateway를 거치지 않고 로그인하면 난수가 없어 토큰을 받지 못한다. 브라우저 없이 로그인하는 시험도 gateway의 역할을 대신해야 한다.
- 코드를 교환하는 도중에 실패하면 사용자는 로그인을 처음부터 다시 한다.
- OAuth provider에 등록한 redirect 주소를 gateway의 주소로 바꿔야 한다.
