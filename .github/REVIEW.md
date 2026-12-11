# GitHub 워크플로 리뷰 규칙

관련 결정: ADR 037(코드 리뷰 2단 구성).

## P1로 지적하는 것

- PR 제목·본문·브랜치 이름·SHA 같은 이벤트 값을 `run`에 `${{ }}`로 바로 넣는 것. 이 값은 `env`로 넘긴다
- 워크플로나 job의 `permissions`를 넓히는 것
- PR 내용을 모델에 넣는 job에 쓰기 권한이나 셸을 주는 것
- 외부 액션을 커밋 SHA가 아니라 태그나 브랜치로 고정하는 것
- `actions/checkout`에서 `persist-credentials: false`를 빼는 것
