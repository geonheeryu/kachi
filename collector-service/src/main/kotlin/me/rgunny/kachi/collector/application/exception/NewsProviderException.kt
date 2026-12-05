package me.rgunny.kachi.collector.application.exception

import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderFailureReason

/**
 * 뉴스 provider 호출이 사유가 분류된 채 실패했음을 알리는 예외.
 *
 * [detail]은 status나 원인 예외의 메시지처럼 호출 시점에만 아는 값이다.
 */
class NewsProviderException(
    val source: NewsSource,
    errorCode: NewsProviderErrorCode,
    detail: String? = null,
    cause: Throwable? = null
) : CollectorException(
    errorCode = errorCode,
    message = messageOf(errorCode, detail),
    cause = cause
) {
    val failureReason: ProviderFailureReason = errorCode.failureReason
}
