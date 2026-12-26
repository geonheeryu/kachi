package me.rgunny.kachi.notification.service.adapter.inbound.web.response

import java.time.Instant

/**
 * API 실패 응답의 오류 정보.
 *
 * @property details 다음 요청을 정하는 데 필요한 지금 값(없으면 빈 map).
 */
data class ErrorResponse(
    val code: String,
    val message: String,
    val errors: List<FieldError>,
    val details: Map<String, Any>,
    val timestamp: Instant,
) {
    companion object {
        fun of(
            code: ErrorCode,
            message: String? = null,
            errors: List<FieldError> = emptyList(),
            details: Map<String, Any> = emptyMap(),
        ): ErrorResponse {
            return ErrorResponse(
                code = code.name,
                message = message ?: code.message,
                errors = errors,
                details = details,
                timestamp = Instant.now(),
            )
        }
    }
}
