package me.rgunny.kachi.ai.application.exception

/**
 * ai-service application 예외가 노출하는 에러 코드 규약.
 */
interface AiErrorCode {
    val code: String
    val message: String
}
