package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord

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
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.WebhookUriParser
import me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord.dto.DiscordWebhookResult
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatusCode

/**
 * Discord incoming webhook 기반 NotificationSender adapter.
 *
 * Discord webhook은 wait=false 기본값에서 성공 시 204 No Content를 반환할 수 있고,
 * rate limit은 429와 Retry-After/X-RateLimit-Reset-After header로 표현된다.
 * coroutine 취소는 외부 채널 장애가 아니므로 failure 결과로 변환하지 않는다.
 */
class DiscordNotificationSender internal constructor(
    private val client: DiscordWebhookClient,
) : NotificationSender {

    override fun supports(channel: NotificationChannel): Boolean {
        return channel == NotificationChannel.DISCORD
    }

    override suspend fun send(command: SendNotificationCommand): SendNotificationResult {
        require(command.channel == NotificationChannel.DISCORD) {
            "DiscordNotificationSender only supports DISCORD channel"
        }
        if (command.message.isBlank()) {
            return SendNotificationResult.PermanentFailure(
                RetryFailure.external(
                    code = "DISCORD_BLANK_MESSAGE",
                    message = "discord webhook message must not be blank",
                    source = FailureSource.VENDOR,
                    category = FailureCategory.VALIDATION_ERROR,
                )
            )
        }

        val uri = WebhookUriParser.parseOrNull(command.address)
            ?: return SendNotificationResult.PermanentFailure(
                RetryFailure.of(
                    code = RetryFailureCode.INVALID_RECIPIENT,
                    message = "discord webhook address is not a valid http url",
                )
            )

        val content = DiscordContent.of(command.message)
        if (content.isCut) {
            log.warn(
                "discord message truncated notificationId={} length={} max={}",
                command.notificationId,
                content.fullLength,
                DiscordContent.MAX_LENGTH,
            )
        }

        return try {
            val response = client.send(webhookUri = uri, content = content.text)

            classify(response)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            classifyRequestFailure(exception)
        }
    }

    private fun classify(response: DiscordWebhookResult): SendNotificationResult {
        val status = HttpStatusCode.valueOf(response.statusCode)

        return when {
            status.is2xxSuccessful -> SendNotificationResult.Success()
            response.statusCode == HTTP_TOO_MANY_REQUESTS -> SendNotificationResult.RateLimited(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_RATE_LIMITED,
                    message = "discord webhook rate limited",
                    statusCode = response.statusCode,
                    retryAfterMillis = response.retryAfterMillis,
                )
            )
            VendorRequestFailureClassifier.isOutcomeUnknownStatus(response.statusCode) -> SendNotificationResult.OutcomeUnknown(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_OUTCOME_UNKNOWN,
                    message = "discord webhook outcome unknown. status=${response.statusCode}",
                    statusCode = response.statusCode,
                )
            )
            status.is5xxServerError -> SendNotificationResult.TransientFailure(
                RetryFailure.of(
                    code = RetryFailureCode.VENDOR_TRANSIENT_ERROR,
                    message = "discord webhook transient error. status=${response.statusCode}",
                    statusCode = response.statusCode,
                )
            )
            else -> SendNotificationResult.PermanentFailure(
                RetryFailure.external(
                    code = "DISCORD_WEBHOOK_PERMANENT_ERROR",
                    message = "discord webhook permanent error. status=${response.statusCode}",
                    source = FailureSource.VENDOR,
                    category = permanentFailureCategory(response.statusCode),
                    statusCode = response.statusCode,
                )
            )
        }
    }

    private fun classifyRequestFailure(exception: Exception): SendNotificationResult {
        return VendorRequestFailureClassifier.classify(
            exception = exception,
            operation = "discord webhook",
            requestFailedCode = "DISCORD_WEBHOOK_REQUEST_FAILED",
            log = log,
        )
    }

    private fun permanentFailureCategory(statusCode: Int): FailureCategory {
        return if (statusCode == HTTP_UNAUTHORIZED || statusCode == HTTP_FORBIDDEN) {
            FailureCategory.AUTHORIZATION_ERROR
        } else {
            FailureCategory.VALIDATION_ERROR
        }
    }

    private companion object {
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        val log = LoggerFactory.getLogger(DiscordNotificationSender::class.java)
    }
}
