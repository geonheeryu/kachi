# ai-service 리뷰 지시

LLM 후보 모델(`domain/llm/LlmModel.kt`, `application*.yaml`의 `llm` 설정)을 더하거나 바꾸지 않는 PR이면 건너뛴다.

## 질문으로 내는 것

- 모델을 더하거나 바꾸는데 PR 본문의 `## 테스트`에 `./gradlew :ai-service:realTest` 실행 결과가 없는 것. CI는 realTest를 돌리지 않는다(`docs/테스트전략.md` 실호출 테스트)
