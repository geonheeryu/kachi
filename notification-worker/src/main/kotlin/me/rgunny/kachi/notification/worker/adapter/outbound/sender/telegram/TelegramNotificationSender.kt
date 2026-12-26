package me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationCommand
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.application.port.outbound.sender.NotificationSender
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.retry.FailureCategory
import me.rgunny.kachi.notification.domain.retry.FailureSource
import me.rgunny.kachi.notification.domain.retry.RetryFailure
import me.rgunny.kachi.notification.domain.retry.RetryFailureCode
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.VendorRequestFailureClassifier
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto.TelegramOkState
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.telegram.dto.TelegramSendMessageResult
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatusCode

/**
 * Telegram Bot API sendMessage 기반 NotificationSender adapter.
 *
 * Telegram Bot API 응답은 HTTP status와 별개로 JSON body의 ok/error_code/parameters.retry_after를 같이 확인해야 한다.
 * coroutine 취소는 외부 채널 장애가 아니므로 failure 결과로 변환하지 않는다.
 * 수신 주소가 chat id다.
 */
class TelegramNotificationSender internal constructor(
    private val client: TelegramSendMessageClient,
) : NotificationSender {

    override fun supports(channel: NotificationChannel): Boolean {
        return channel == NotificationChannel.TELEGRAM
    }

    override suspend fun send(command: SendNotificationCommand): SendNotificationResult {
        require(command.channel == NotificationChannel.TELEGRAM) {
            "TelegramNotificationSender only supports TELEGRAM channel"
        }
        if (command.message.isBlank()) {
            return SendNotificationResult.PermanentFailure(
                RetryFailure.external(
                    code = "TELEGRAM_BLANK_MESSAGE",
                    message = "telegram sendMessage message must not be blank",
                    source = FailureSource.VENDOR,
                    category = FailureCategory.VALIDATION_ERROR,
                )
            )
        }

        if (command.address.isBlank()) {
            return SendNotificationResult.PermanentFailure(
                RetryFailure.external(
                    code = "TELEGRAM_INVALID_RECIPIENT",
                    message = "telegram chat_id must not be blank",
                    source = FailureSource.VENDOR,
                    category = FailureCategory.VALIDATION_ERROR,
                )
            )
        }

        if (command.message.length > MAX_TEXT_LENGTH) {
            return SendNotificationResult.PermanentFailure(
                RetryFailure.external(
                    code = "TELEGRAM_MESSAGE_TOO_LONG",
                    message = "telegram message text length must be less than or equal to $MAX_TEXT_LENGTH",
                    source = FailureSource.VENDOR,
                    category = FailureCategory.VALIDATION_ERROR,
                )
            )
        }

        return try {
            val response = client.sendMessage(
                chatId = command.address,
                text = command.message,
            )

            classify(response)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            classifyRequestFailure(exception)
        }
    }

    private fun classify(response: TelegramSendMessageResult): SendNotificationResult {
        val status = HttpStatusCode.valueOf(response.statusCode)

        return when {
            status.is2xxSuccessful && response.ok == TelegramOkState.OK -> SendNotificationResult.Success()
            status.is2xxSuccessful && response.ok == TelegramOkState.UNCONFIRMED -> SendNotificationResult.OutcomeUnknown(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_OUTCOME_UNKNOWN,
                    message = "telegram sendMessage outcome unknown. status=${response.statusCode}, ok unconfirmed",
                    statusCode = response.statusCode,
                )
            )
            response.errorCode == HTTP_TOO_MANY_REQUESTS || response.statusCode == HTTP_TOO_MANY_REQUESTS -> {
                SendNotificationResult.RateLimited(
                    RetryFailure.of(
                        code = RetryFailureCode.VENDOR_RATE_LIMITED,
                        message = failureMessage("telegram sendMessage rate limited", response),
                        statusCode = response.statusCode,
                        retryAfterMillis = response.retryAfterMillis,
                    )
                )
            }
            VendorRequestFailureClassifier.isOutcomeUnknownStatus(response.statusCode) -> SendNotificationResult.OutcomeUnknown(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_OUTCOME_UNKNOWN,
                    message = failureMessage("telegram sendMessage outcome unknown", response),
                    statusCode = response.statusCode,
                )
            )
            status.is5xxServerError -> SendNotificationResult.TransientFailure(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_TRANSIENT_ERROR,
                    message = failureMessage("telegram sendMessage transient error", response),
                    statusCode = response.statusCode,
                )
            )
            else -> SendNotificationResult.PermanentFailure(
                RetryFailure.external(
                    code = "TELEGRAM_SEND_MESSAGE_PERMANENT_ERROR",
                    message = failureMessage("telegram sendMessage permanent error", response),
                    source = FailureSource.VENDOR,
                    category = permanentFailureCategory(response),
                    statusCode = response.statusCode,
                )
            )
        }
    }

    private fun classifyRequestFailure(exception: Exception): SendNotificationResult {
        return VendorRequestFailureClassifier.classify(
            exception = exception,
            operation = "telegram sendMessage",
            requestFailedCode = "TELEGRAM_SEND_MESSAGE_REQUEST_FAILED",
            log = log,
        )
    }

    private fun permanentFailureCategory(response: TelegramSendMessageResult): FailureCategory {
        return if (
            response.statusCode == HTTP_UNAUTHORIZED ||
            response.statusCode == HTTP_FORBIDDEN ||
            response.errorCode == HTTP_UNAUTHORIZED ||
            response.errorCode == HTTP_FORBIDDEN
        ) {
            FailureCategory.AUTHORIZATION_ERROR
        } else {
            FailureCategory.VALIDATION_ERROR
        }
    }

    private fun failureMessage(prefix: String, response: TelegramSendMessageResult): String {
        val description = response.description
        return if (description.isNullOrBlank()) {
            "$prefix. status=${response.statusCode}"
        } else {
            "$prefix. status=${response.statusCode}, description=$description"
        }
    }

    private companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val MAX_TEXT_LENGTH = 4096
        val log = LoggerFactory.getLogger(TelegramNotificationSender::class.java)
    }
}
