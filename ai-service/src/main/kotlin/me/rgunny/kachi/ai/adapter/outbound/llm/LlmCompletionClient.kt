package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.application.exception.LlmProviderException

/**
 * 모델 하나에 메시지를 보내고 생성된 텍스트를 받는 전송 계약.
 *
 * API 규격마다 구현이 하나다.
 * 응답 text는 JSON 객체 하나를 담아야 하고, 구현은 규격이 주는 수단으로 그것을 요청한다.
 * 응답이 주지 않은 값은 [LlmCompletion]이 정한 값으로 채워 돌려준다.
 * 실패는 전부 [LlmProviderException]이다.
 */
interface LlmCompletionClient {

    suspend fun complete(request: LlmCompletionRequest): LlmCompletion
}
