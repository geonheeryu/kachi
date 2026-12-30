package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.RouteSummaryNotificationUseCase
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationOutcome
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteSummaryCommand
import me.rgunny.kachi.notification.routing.domain.RoutingJobId
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobTransitionConflictException
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetricContract
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetrics
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

@DisplayName("AiSummaryCreatedKafkaListener")
class AiSummaryCreatedKafkaListenerTest {

    private val useCase = CapturingRouteSummaryUseCase()
    private val registry = SimpleMeterRegistry()
    private val listener = AiSummaryCreatedKafkaListener(
        routeSummaryNotificationUseCase = useCase,
        jsonMapper = JsonMapper.builder().findAndAddModules().build(),
        metrics = NotificationRoutingMetrics(registry),
        clock = Clock.offset(RoutingTestFixture.CLOCK, ROUTING_DELAY),
    )

    @Test
    @DisplayName("정상 payload는 routing use case로 전달하고 routed를 계측한다")
    fun consume() {
        listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON.trimIndent())

        val command = useCase.lastCommand
        requireNotNull(command)
        assertEquals("summary-1", command.summaryId)
        assertEquals("story-1", command.storyId)
        assertEquals(1, command.version)
        assertEquals(listOf("nvidia", "tsmc"), command.keywords)
        assertCounter("SUMMARY", "routed")
    }

    @Test
    @DisplayName("JSON 파싱 실패는 invalid ai event 예외로 분류한다")
    fun rejectInvalidJson() {
        assertFailsWith<InvalidAiEventMessageException> { listener.consume("{ invalid-json") }

        assertNull(useCase.lastCommand)
        assertCounter("SUMMARY", "invalid")
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 3])
    @DisplayName("schemaVersion이 2가 아니면 invalid ai event 예외로 분류한다")
    fun rejectUnsupportedSchemaVersion(schemaVersion: Int) {
        assertFailsWith<InvalidAiEventMessageException> {
            listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON.replace("\"schemaVersion\": 2", "\"schemaVersion\": $schemaVersion"))
        }

        assertNull(useCase.lastCommand)
        assertCounter("SUMMARY", "invalid")
    }

    @Test
    @DisplayName("keywords가 100개를 넘으면 invalid ai event 예외로 분류한다")
    fun rejectTooManyKeywords() {
        val keywords = (1..101).joinToString(", ") { "\"k$it\"" }

        assertFailsWith<InvalidAiEventMessageException> {
            listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON.replace("[\"nvidia\", \"tsmc\"]", "[$keywords]"))
        }

        assertNull(useCase.lastCommand)
        assertCounter("SUMMARY", "invalid")
    }

    @Test
    @DisplayName("목록에 null이 든 payload는 invalid ai event 예외로 분류한다")
    fun rejectNullElement() {
        assertFailsWith<InvalidAiEventMessageException> {
            listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON.replace("[\"nvidia\", \"tsmc\"]", "[null]"))
        }

        assertNull(useCase.lastCommand)
        assertCounter("SUMMARY", "invalid")
    }

    @Test
    @DisplayName("use case 예외는 전파하고 failed를 계측한다")
    fun propagateFailure() {
        useCase.failure = IllegalStateException("user-service down")

        assertFailsWith<IllegalStateException> { listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON) }

        assertCounter("SUMMARY", "failed")
    }

    @Test
    @DisplayName("요약 생성 시각부터 라우팅이 끝난 시각까지를 지연으로 기록한다")
    fun recordRoutingDelay() {
        listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON)

        val timer = registry.get(NotificationRoutingMetricContract.Names.ROUTING_DELAY).timer()
        assertEquals(1L, timer.count())
        assertEquals(ROUTING_DELAY.toSeconds().toDouble(), timer.totalTime(TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("수신자가 0명이면 no_recipient로 세고 지연도 기록한다")
    fun recordDelayWithoutRecipient() {
        useCase.targetCount = 0

        listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON)

        assertCounter("SUMMARY", "no_recipient")
        assertEquals(1L, registry.get(NotificationRoutingMetricContract.Names.ROUTING_DELAY).timer().count())
    }

    @Test
    @DisplayName("이미 라우팅한 요약은 지연과 대상 수를 다시 기록하지 않는다")
    fun doNotRecordDelayWhenSkipped() {
        useCase.outcome = RouteNotificationOutcome.SKIPPED

        listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON)

        assertCounter("SUMMARY", "skipped")
        assertNull(registry.find(NotificationRoutingMetricContract.Names.ROUTING_DELAY).timer())
        assertEquals(0.0, registry.get(NotificationRoutingMetricContract.Names.ROUTING_TARGET).tags("kind", "SUMMARY").counter().count())
    }

    @Test
    @DisplayName("routing job 전이 어긋남은 전파하고 failed 대신 conflict를 계측한다")
    fun recordConflictAndPropagate() {
        val conflict = RoutingJobTransitionConflictException(eventKey = "event-key-1", expectedCursor = null)
        useCase.failure = conflict

        val thrown = assertFailsWith<RoutingJobTransitionConflictException> {
            listener.consume(RoutingTestFixture.SUMMARY_CREATED_JSON)
        }

        assertSame(conflict, thrown)
        assertCounter("SUMMARY", "conflict")
        assertCounter("SUMMARY", "failed", expected = 0.0)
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

    private class CapturingRouteSummaryUseCase : RouteSummaryNotificationUseCase {
        var lastCommand: RouteSummaryCommand? = null
            private set
        var failure: RuntimeException? = null
        var outcome: RouteNotificationOutcome = RouteNotificationOutcome.ROUTED
        var targetCount: Int = 2

        override suspend fun routeSummary(command: RouteSummaryCommand): RouteNotificationResult {
            lastCommand = command
            failure?.let { throw it }
            return RouteNotificationResult(RoutingJobId.newId(), outcome, targetCount, targetCount)
        }
    }

    private companion object {
        val ROUTING_DELAY: Duration = Duration.ofSeconds(42)
    }
}
