package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetricContract
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetrics
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.RouteExclusionNotificationUseCase
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.RouteExclusionCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationOutcome
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult
import me.rgunny.kachi.notification.routing.domain.RoutingJobId
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobTransitionConflictException
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

@DisplayName("AiStoryArticlesExcludedKafkaListener")
class AiStoryArticlesExcludedKafkaListenerTest {

    private val useCase = CapturingRouteExclusionUseCase()
    private val registry = SimpleMeterRegistry()
    private val listener = AiStoryArticlesExcludedKafkaListener(
        routeExclusionNotificationUseCase = useCase,
        jsonMapper = JsonMapper.builder().findAndAddModules().build(),
        metrics = NotificationRoutingMetrics(registry),
    )

    @Test
    @DisplayName("정상 payload는 기사 제외 routing use case로 전달하고 계측한다")
    fun consume() {
        listener.consume(RoutingTestFixture.STORY_ARTICLES_EXCLUDED_JSON.trimIndent())

        val command = useCase.lastCommand
        requireNotNull(command)
        assertEquals(7, command.cutSeq)
        assertEquals("story-1", command.storyId)
        assertCounter("EXCLUSION", "skipped")
    }

    @Test
    @DisplayName("JSON 파싱 실패는 invalid ai event 예외로 분류한다")
    fun rejectInvalidJson() {
        assertFailsWith<InvalidAiEventMessageException> { listener.consume("not json") }

        assertNull(useCase.lastCommand)
        assertCounter("EXCLUSION", "invalid")
    }

    @Test
    @DisplayName("지원하지 않는 schemaVersion은 invalid ai event 예외로 분류한다")
    fun rejectUnsupportedSchemaVersion() {
        assertFailsWith<InvalidAiEventMessageException> {
            listener.consume(RoutingTestFixture.STORY_ARTICLES_EXCLUDED_JSON.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"))
        }

        assertNull(useCase.lastCommand)
        assertCounter("EXCLUSION", "invalid")
    }

    @Test
    @DisplayName("기사 목록에 null이 든 payload는 invalid ai event 예외로 분류한다")
    fun rejectNullArticle() {
        assertFailsWith<InvalidAiEventMessageException> {
            listener.consume(RoutingTestFixture.STORY_ARTICLES_EXCLUDED_JSON.replace(Regex("\"articles\": \\["), "\"articles\": [null, "))
        }

        assertNull(useCase.lastCommand)
        assertCounter("EXCLUSION", "invalid")
    }

    @Test
    @DisplayName("use case 예외는 전파하고 failed를 계측한다")
    fun propagateFailure() {
        useCase.failure = IllegalStateException("mysql down")

        assertFailsWith<IllegalStateException> { listener.consume(RoutingTestFixture.STORY_ARTICLES_EXCLUDED_JSON) }

        assertCounter("EXCLUSION", "failed")
    }

    @Test
    @DisplayName("routing job 전이 어긋남은 전파하고 failed 대신 conflict를 계측한다")
    fun recordConflictAndPropagate() {
        val conflict = RoutingJobTransitionConflictException(eventKey = "event-key-1", expectedCursor = null)
        useCase.failure = conflict

        val thrown = assertFailsWith<RoutingJobTransitionConflictException> {
            listener.consume(RoutingTestFixture.STORY_ARTICLES_EXCLUDED_JSON)
        }

        assertSame(conflict, thrown)
        assertCounter("EXCLUSION", "conflict")
        assertCounter("EXCLUSION", "failed", expected = 0.0)
    }

    private fun assertCounter(kind: String, result: String, expected: Double = 1.0) {
        assertEquals(
            expected,
            registry.get(NotificationRoutingMetricContract.Names.ROUTING)
                .tags("kind", kind, "result", result)
                .counter()
                .count(),
        )
    }

    private class CapturingRouteExclusionUseCase : RouteExclusionNotificationUseCase {
        var lastCommand: RouteExclusionCommand? = null
            private set
        var failure: RuntimeException? = null

        override suspend fun routeExclusion(command: RouteExclusionCommand): RouteNotificationResult {
            lastCommand = command
            failure?.let { throw it }
            return RouteNotificationResult(RoutingJobId.newId(), RouteNotificationOutcome.SKIPPED, 3, 3)
        }
    }
}
