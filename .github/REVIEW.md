# GitHub 워크플로 리뷰 규칙

관련 결정: ADR 037(코드 리뷰 2단 구성).

## P0으로 지적하는 것

- PR 내용을 모델에 넣는 job에 쓰기 권한을 주거나, 그 모델이 쓰는 도구(`--allowedTools`)에 셸을 허용하는 것. 주입된 지시가 토큰이나 비밀 값을 밖으로 내보낼 수 있다

## P1로 지적하는 것

- 워크플로나 job의 `permissions`를 넓히는 것, 새 워크플로에 `permissions`를 두지 않는 것
- 외부 액션을 커밋 SHA 대신 태그나 브랜치로 가리키는 것
- PR 내용을 모델에 넣는 job의 `actions/checkout`에서 `persist-credentials: false`를 빼거나, 그런 job에 이 설정 없이 checkout을 더하는 것
