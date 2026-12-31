package me.rgunny.kachi.notification.routing.config

import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

@DisplayName("NotificationRoutingProperties")
class NotificationRoutingPropertiesTest {

    @Test
    @DisplayName("yaml 키가 바인딩된다")
    fun bind() {
        val source = MapConfigurationPropertySource(
            mapOf(
                "kachi.notification.routing.group-id" to "notification-routing",
                "kachi.notification.routing.request-topic" to "notification.requested",
                "kachi.notification.routing.auto-offset-reset" to "earliest",
                "kachi.notification.routing.topics.summary-created" to "ai.summary.created",
                "kachi.notification.routing.topics.story-quarantined" to "ai.story.quarantined",
                "kachi.notification.routing.topics.story-articles-excluded" to "ai.story.articles-excluded",
                "kachi.notification.routing.dlt.topic" to "notification.routing.dlt",
                "kachi.notification.routing.retry.initial-backoff" to "1s",
                "kachi.notification.routing.retry.max-backoff" to "30s",
                "kachi.notification.routing.retry.multiplier" to "2.0",
                "kachi.notification.routing.retry.processing-allowance" to "153s",
                "kachi.notification.routing.user-service.base-url" to "http://localhost:8080",
                "kachi.notification.routing.user-service.token" to "service-token",
                "kachi.notification.routing.user-service.recipients-search-path" to "/api/v1/internal/subscriptions/recipients/search",
                "kachi.notification.routing.user-service.page-size" to "100",
                "kachi.notification.routing.user-service.users-path" to "/api/v1/internal/users",
                "kachi.notification.routing.user-service.timeout" to "3s",
                "kachi.notification.routing.user-service.max-in-memory-size" to "262144",
            )
        )

        val properties = Binder(source)
            .bind(NotificationRoutingProperties.PREFIX, NotificationRoutingProperties::class.java)
            .get()

        assertEquals("notification-routing", properties.groupId)
        assertEquals("notification.requested", properties.requestTopic)
        assertEquals("earliest", properties.autoOffsetReset)
        assertEquals("ai.summary.created", properties.topics.summaryCreated)
        assertEquals("ai.story.quarantined", properties.topics.storyQuarantined)
        assertEquals("ai.story.articles-excluded", properties.topics.storyArticlesExcluded)
        assertEquals("notification.routing.dlt", properties.dlt.topic)
        assertEquals(Duration.ofSeconds(1), properties.retry.initialBackoff)
        assertEquals(Duration.ofSeconds(30), properties.retry.maxBackoff)
        assertEquals(2.0, properties.retry.multiplier)
        assertEquals(Duration.ofSeconds(153), properties.retry.processingAllowance)
        assertEquals("http://localhost:8080", properties.userService.baseUrl)
        assertEquals("service-token", properties.userService.token)
        assertEquals("/api/v1/internal/subscriptions/recipients/search", properties.userService.recipientsSearchPath)
        assertEquals(100, properties.userService.pageSize)
        assertEquals("/api/v1/internal/users", properties.userService.usersPath)
        assertEquals(Duration.ofSeconds(3), properties.userService.timeout)
        assertEquals(262144, properties.userService.maxInMemorySize)
    }

    @Test
    @DisplayName("필수 값 공백과 범위 위반은 거부한다")
    fun rejectInvalid() {
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(groupId = " ") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(requestTopic = "") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(autoOffsetReset = "") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(summaryCreatedTopic = "") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(storyQuarantinedTopic = " ") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(storyArticlesExcludedTopic = " ") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(dltTopic = "") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(initialBackoff = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(maxBackoff = Duration.ofMillis(999)) }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(multiplier = 0.9) }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(processingAllowance = Duration.ofMillis(-1)) }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(recipientsSearchPath = "") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(pageSize = 0) }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(pageSize = 101) }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(usersPath = "") }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(timeout = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { RoutingTestFixture.properties(maxInMemorySize = 0) }
    }

    @Test
    @DisplayName("page-size는 1과 user-service 상한 100을 허용한다")
    fun acceptPageSizeBounds() {
        assertEquals(1, RoutingTestFixture.properties(pageSize = 1).userService.pageSize)
        assertEquals(100, RoutingTestFixture.properties(pageSize = 100).userService.pageSize)
    }

    @Test
    @DisplayName("user-service base-url이 없으면 기동 실패 메시지로 거부한다")
    fun rejectWithoutBaseUrl() {
        val exception = assertFailsWith<IllegalArgumentException> {
            RoutingTestFixture.properties(baseUrl = "")
        }

        assertEquals(NotificationRoutingProperties.NO_USER_SERVICE_BASE_URL_MESSAGE, exception.message)
    }

    @Test
    @DisplayName("서비스 토큰이 없으면 기동 실패 메시지로 거부한다")
    fun rejectWithoutToken() {
        val exception = assertFailsWith<IllegalArgumentException> {
            RoutingTestFixture.properties(token = "")
        }

        assertEquals(NotificationRoutingProperties.NO_USER_SERVICE_TOKEN_MESSAGE, exception.message)
    }

    @Test
    @DisplayName("설정을 문자열로 바꿔도 서비스 토큰이 드러나지 않는다")
    fun hideToken() {
        assertFalse("service-token" in RoutingTestFixture.properties().toString())
    }
}
