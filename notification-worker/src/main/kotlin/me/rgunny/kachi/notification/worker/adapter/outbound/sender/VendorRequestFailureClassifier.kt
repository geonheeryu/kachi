package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.retry.FailureCategory
import me.rgunny.kachi.notification.domain.retry.FailureSource
import me.rgunny.kachi.notification.domain.retry.RetryFailure
import me.rgunny.kachi.notification.domain.retry.RetryFailureCode
import org.slf4j.Logger

/**
 * vendor HTTP 호출의 요청 예외와 응답 timeout status를 나누는 공통 분류기.
 *
 * 요청을 보내기 전의 실패만 재시도할 수 있는 일시 실패로 보고, 그 밖의 예외는 모두 결과 불명으로 본다.
 */
internal object VendorRequestFailureClassifier {
    private const val HTTP_GATEWAY_TIMEOUT = 504
    private const val HTTP_CLOUDFLARE_TIMEOUT = 524

    /**
     * 앞단이 vendor 서버의 응답을 제때 받지 못했다는 status인지 판정하는 함수.
     *
     * 524는 Cloudflare가 vendor 서버에 연결한 뒤 제한 시간 안에 응답을 받지 못했을 때 돌려주는 비표준 status다.
     */
    fun isOutcomeUnknownStatus(statusCode: Int): Boolean {
        return statusCode == HTTP_GATEWAY_TIMEOUT || statusCode == HTTP_CLOUDFLARE_TIMEOUT
    }

    /**
     * 요청 예외를 결과 불명, 연결 timeout, 요청 실패 중 하나로 분류하는 함수.
     *
     * @param operation 실패 message와 로그의 앞에 붙는 vendor 호출 이름. 예: `slack webhook`
     * @param requestFailedCode 요청을 보내기 전의 실패 가운데 연결 timeout이 아닌 것에 붙는 실패 코드. 예: `SLACK_WEBHOOK_REQUEST_FAILED`
     * @param log 결과 불명을 남기는 sender의 logger
     */
    fun classify(
        exception: Exception,
        operation: String,
        requestFailedCode: String,
        log: Logger,
    ): SendNotificationResult {
        val exceptionNames = VendorHttpExceptionClassifier.exceptionNames(exception)

        if (!VendorHttpExceptionClassifier.isNotSent(exception)) {
            log.warn("{} outcome unknown. exception={}", operation, exceptionNames)
            return SendNotificationResult.OutcomeUnknown(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_OUTCOME_UNKNOWN,
                    message = "$operation outcome unknown. exception=$exceptionNames",
                )
            )
        }

        if (VendorHttpExceptionClassifier.isConnectTimeout(exception)) {
            return SendNotificationResult.TransientFailure(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_TIMEOUT,
                    message = "$operation connect timeout. exception=$exceptionNames",
                )
            )
        }

        return SendNotificationResult.TransientFailure(
            RetryFailure.external(
                code = requestFailedCode,
                message = "$operation request failed. exception=$exceptionNames",
                source = FailureSource.NETWORK,
                category = FailureCategory.TRANSIENT_ERROR,
            )
        )
    }
}
