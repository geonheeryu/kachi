# ai-service 리뷰 규칙

## 질문으로 올리는 것

- **realTest 결과**: LLM 후보 모델(`domain/llm/LlmModel.kt`, `kachi.ai.llm.uses.<용도>.candidates` 설정)을 더하거나 바꾸면서 PR 본문의 `## 테스트` 절에 `./gradlew :ai-service:realTest` 실행 결과가 없는 것. CI는 realTest를 돌리지 않는다(`docs/테스트전략.md` 실호출 테스트). PR 전 리뷰어는 PR 본문을 받지 않아 이 항목을 보지 않는다
