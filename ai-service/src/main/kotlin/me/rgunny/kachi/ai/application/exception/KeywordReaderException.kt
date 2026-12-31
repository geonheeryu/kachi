package me.rgunny.kachi.ai.application.exception

/**
 * 활성 키워드를 확정하지 못한 실패.
 */
class KeywordReaderException(
    errorCode: KeywordReaderErrorCode,
    detail: String? = null
) : AiException(
    errorCode = errorCode,
    message = messageOf(errorCode, detail)
)
