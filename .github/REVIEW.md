# GitHub 워크플로 리뷰 규칙

## P0으로 지적하는 것

- **모델 job 권한**: PR 내용을 모델에 넣는 job에 쓰기 권한을 주는 것, 그 job의 모델 도구(`--allowedTools`)에 셸·편집·웹 도구를 더하는 것, `--permission-mode default`나 `--setting-sources user`를 바꾸는 것. 주입된 지시가 토큰이나 비밀 값을 밖으로 내보낼 수 있다
- **트리거 변경**: secret을 쓰거나 PR 내용을 모델에 넣는 워크플로의 트리거를 `pull_request_target`으로 바꾸는 것
- **판정 기준 출처**: 2단 워크플로가 PR head가 아닌 커밋(base 또는 `main`)에서 꺼내던 지침, `REVIEW.md`, 스크립트를 PR head에서 꺼내게 바꾸는 것

## P1로 지적하는 것

- **권한 확대**: 이미 있는 워크플로나 job의 `permissions`를 넓히는 것, 새 워크플로에 `permissions`를 두지 않는 것
- **액션 고정**: 외부 액션을 커밋 SHA 대신 태그나 브랜치로 가리키는 것
- **자격 증명 남김**: PR 내용을 모델에 넣는 job의 `actions/checkout`에서 `persist-credentials: false`를 빼거나, 그런 job에 이 설정 없이 checkout을 더하는 것
