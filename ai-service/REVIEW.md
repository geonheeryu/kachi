# ai-service 리뷰 규칙

이 파일은 PR이 LLM 후보 모델(`domain/llm/LlmModel.kt`, `application*.yaml`의 `llm` 설정)을 더하거나 바꿨을 때 적용한다.

## 질문으로 올리는 것

- 모델을 더하거나 바꾸면서 PR 본문의 `## 테스트` 절에 `./gradlew :ai-service:realTest` 실행 결과가 없는 것. CI는 realTest를 돌리지 않는다(`docs/테스트전략.md` 실호출 테스트). PR 전 리뷰어는 PR 본문을 받지 않아 이 항목을 보지 않는다
