# 워크플로 리뷰 지시

관련 결정: ADR 037(코드 리뷰 2단 구성).

## P1로 내는 것

- PR 제목·본문·브랜치 이름·SHA 같은 이벤트 값을 `run`에 `${{ }}`로 직접 넣는 것. 값은 `env`로 넘긴다
- `permissions`를 넓히는 것, PR 내용을 다루는 job에 쓰기 권한이나 secret을 주는 것
- 외부 액션을 커밋 SHA가 아닌 태그나 브랜치로 고정하는 것
- `actions/checkout`에서 `persist-credentials: false`를 빼는 것
