package me.rgunny.kachi.notification.routing.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** ai 이벤트 consumer, 접수 topic producer, user-service 클라이언트 설정. */
@ConfigurationProperties(prefix = NotificationRoutingProperties.PREFIX)
data class NotificationRoutingProperties(
    val groupId: String,
    val requestTopic: String,
    val autoOffsetReset: String,
    val topics: Topics,
    val dlt: Dlt,
    val retry: Retry,
    val userService: UserService,
) {
    companion object {
        const val PREFIX = "kachi.notification.routing"
        const val MAX_USER_SERVICE_PAGE_SIZE = 100
        const val NO_USER_SERVICE_BASE_URL_MESSAGE =
            "user-service base-url이 없습니다. `$PREFIX.user-service.base-url`을 지정하십시오"
        const val NO_USER_SERVICE_TOKEN_MESSAGE =
            "user-service에 보낼 서비스 토큰이 없습니다. `$PREFIX.user-service.token`을 지정하십시오"
    }

    init {
        require(groupId.isNotBlank()) { "group-id는 비어 있을 수 없습니다" }
        require(requestTopic.isNotBlank()) { "request-topic은 비어 있을 수 없습니다" }
        require(autoOffsetReset.isNotBlank()) { "auto-offset-reset은 비어 있을 수 없습니다" }
        require(userService.baseUrl.isNotBlank()) { NO_USER_SERVICE_BASE_URL_MESSAGE }
        require(userService.token.isNotBlank()) { NO_USER_SERVICE_TOKEN_MESSAGE }
    }

    data class Topics(
        val summaryCreated: String,
        val storyQuarantined: String,
        val storyArticlesExcluded: String,
    ) {
        init {
            require(summaryCreated.isNotBlank()) { "summary-created topic은 비어 있을 수 없습니다" }
            require(storyQuarantined.isNotBlank()) { "story-quarantined topic은 비어 있을 수 없습니다" }
            require(storyArticlesExcluded.isNotBlank()) { "story-articles-excluded topic은 비어 있을 수 없습니다" }
        }
    }

    data class Dlt(
        val topic: String,
    ) {
        init {
            require(topic.isNotBlank()) { "dlt topic은 비어 있을 수 없습니다" }
        }
    }

    /**
     * 같은 레코드를 다시 처리하는 간격.
     *
     * 횟수의 상한은 없다.
     * processingAllowance는 레코드 하나를 한 번 처리하는 시간으로 잡은 여유이며 처리를 멈추는 timeout이 아니다.
     */
    data class Retry(
        val initialBackoff: Duration,
        val maxBackoff: Duration,
        val multiplier: Double,
        val processingAllowance: Duration,
    ) {
        init {
            require(!initialBackoff.isNegative && !initialBackoff.isZero) { "retry.initial-backoff는 0보다 커야 합니다" }
            require(maxBackoff >= initialBackoff) { "retry.max-backoff는 initial-backoff 이상이어야 합니다" }
            require(multiplier >= 1.0) { "retry.multiplier는 1 이상이어야 합니다" }
            require(!processingAllowance.isNegative) { "retry.processing-allowance는 0 이상이어야 합니다" }
        }
    }

    /**
     * user-service 클라이언트의 설정.
     *
     * data class면 toString에 [token]이 드러난다.
     */
    class UserService(
        val baseUrl: String,
        /** user-service가 호출자를 알아보는 서비스 토큰. */
        val token: String,
        val recipientsSearchPath: String,
        val pageSize: Int,
        val usersPath: String,
        val timeout: Duration,
        val maxInMemorySize: Int,
    ) {
        init {
            require(recipientsSearchPath.isNotBlank()) { "user-service.recipients-search-path는 비어 있을 수 없습니다" }
            require(pageSize in 1..MAX_USER_SERVICE_PAGE_SIZE) {
                "user-service.page-size는 1 이상 $MAX_USER_SERVICE_PAGE_SIZE 이하여야 합니다"
            }
            require(usersPath.isNotBlank()) { "user-service.users-path는 비어 있을 수 없습니다" }
            require(!timeout.isNegative && !timeout.isZero) { "user-service.timeout은 0보다 커야 합니다" }
            require(maxInMemorySize > 0) { "user-service.max-in-memory-size는 0보다 커야 합니다" }
        }
    }
}
