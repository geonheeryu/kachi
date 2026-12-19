package me.rgunny.kachi.collector.application.exception

import me.rgunny.kachi.collector.domain.ProviderFailureReason

/**
 * 뉴스 provider 호출 실패의 에러 코드.
 *
 * 코드마다 수집 실행에 기록할 [failureReason]이 하나씩 대응한다.
 */
enum class NewsProviderErrorCode(
    override val code: String,
    override val message: String,
    val failureReason: ProviderFailureReason
) : CollectorErrorCode {
    TIMEOUT(
        code = "NEWS_PROVIDER_TIMEOUT",
        message = "news provider request timed out",
        failureReason = ProviderFailureReason.TIMEOUT
    ),
    RATE_LIMITED(
        code = "NEWS_PROVIDER_RATE_LIMITED",
        message = "news provider rejected the request by rate limit",
        failureReason = ProviderFailureReason.RATE_LIMITED
    ),
    CLIENT_ERROR(
        code = "NEWS_PROVIDER_CLIENT_ERROR",
        message = "news provider rejected the request",
        failureReason = ProviderFailureReason.CLIENT_ERROR
    ),
    SERVER_ERROR(
        code = "NEWS_PROVIDER_SERVER_ERROR",
        message = "news provider failed to handle the request",
        failureReason = ProviderFailureReason.SERVER_ERROR
    ),
    NETWORK_ERROR(
        code = "NEWS_PROVIDER_NETWORK_ERROR",
        message = "news provider could not be reached",
        failureReason = ProviderFailureReason.NETWORK_ERROR
    ),
    INVALID_RESPONSE(
        code = "NEWS_PROVIDER_INVALID_RESPONSE",
        message = "news provider response could not be read",
        failureReason = ProviderFailureReason.INVALID_RESPONSE
    ),
    UNKNOWN(
        code = "NEWS_PROVIDER_UNKNOWN",
        message = "news provider request failed by unclassified cause",
        failureReason = ProviderFailureReason.UNKNOWN
    )
}
