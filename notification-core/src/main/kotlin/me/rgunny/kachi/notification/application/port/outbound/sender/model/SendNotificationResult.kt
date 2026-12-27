package me.rgunny.kachi.notification.application.port.outbound.sender.model

import me.rgunny.kachi.notification.domain.retry.RetryFailure

/**
 * 외부 채널 발송 결과.
 *
 * rate limit은 재시도 대상이지만 vendor 장애와는 성격이 다르므로 transient failure와 분리한다.
 */
sealed interface SendNotificationResult {

    data class Success(
        val providerMessageId: String? = null,
    ) : SendNotificationResult

    data class RateLimited(
        val failure: RetryFailure,
    ) : SendNotificationResult

    data class TransientFailure(
        val failure: RetryFailure,
    ) : SendNotificationResult

    data class PermanentFailure(
        val failure: RetryFailure,
    ) : SendNotificationResult

    /**
     * 채널에 나갔는지 알 수 없는 결과.
     *
     * 다시 보내면 같은 알림이 두 번 갈 수 있다.
     */
    data class OutcomeUnknown(
        val failure: RetryFailure,
    ) : SendNotificationResult
}
