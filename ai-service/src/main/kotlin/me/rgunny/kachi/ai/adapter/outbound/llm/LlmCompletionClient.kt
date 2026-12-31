package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.application.exception.LlmProviderException

/**
 * 모델 하나에 메시지를 보내고 생성된 텍스트를 받는 전송 계약.
 *
 * 구현은 모든 실패를 [LlmProviderException]으로 던져야 한다.
 */
interface LlmCompletionClient {

    suspend fun complete(request: LlmCompletionRequest): LlmCompletion
}
