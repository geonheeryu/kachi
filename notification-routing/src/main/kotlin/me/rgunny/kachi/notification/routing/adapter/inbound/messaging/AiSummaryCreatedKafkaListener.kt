package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.contract.AiSummaryCreatedEvent
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.RouteSummaryNotificationUseCase
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationOutcome
import me.rgunny.kachi.notification.routing.application.service.RoutingEventKey
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobTransitionConflictException
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetrics
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration

/**
 * ai.summary.created 이벤트를 routing command로 바꿔 유스케이스에 넘기는 Kafka 인입 adapter.
 */
@Component
class AiSummaryCreatedKafkaListener(
    private val routeSummaryNotificationUseCase: RouteSummaryNotificationUseCase,
    private val jsonMapper: JsonMapper,
    private val metrics: NotificationRoutingMetrics,
    private val clock: Clock,
) {

    @KafkaListener(
        topics = ["\${kachi.notification.routing.topics.summary-created}"],
        groupId = "\${kachi.notification.routing.group-id}",
        containerFactory = "notificationRoutingKafkaListenerContainerFactory",
        properties = ["auto.offset.reset=\${kachi.notification.routing.auto-offset-reset}"],
    )
    fun consume(@Payload payload: String) = runBlocking {
        val startedAt = System.nanoTime()
        val command = try {
            AiSummaryCreatedEventMapper.toCommand(readEvent(payload))
        } catch (exception: InvalidAiEventMessageException) {
            metrics.recordInvalidRoutingMessage(RoutingJobKind.SUMMARY, elapsed(startedAt))
            throw exception
        } catch (exception: Exception) {
            metrics.recordInvalidRoutingMessage(RoutingJobKind.SUMMARY, elapsed(startedAt))
            throw InvalidAiEventMessageException("invalid ai summary created event", exception)
        }

        val result = try {
            routeSummaryNotificationUseCase.routeSummary(command)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: RoutingJobTransitionConflictException) {
            metrics.recordRoutingConflict(RoutingJobKind.SUMMARY, elapsed(startedAt))
            throw exception
        } catch (exception: Exception) {
            metrics.recordRoutingFailure(RoutingJobKind.SUMMARY, elapsed(startedAt))
            throw exception
        }
        metrics.recordRouting(RoutingJobKind.SUMMARY, result, elapsed(startedAt))
        if (result.outcome == RouteNotificationOutcome.ROUTED) {
            metrics.recordRoutingDelay(Duration.between(command.createdAt, clock.instant()))
        }

        log.info(
            "ai summary routed eventKey={} outcome={} targets={} published={}",
            RoutingEventKey.forSummary(command.storyId, command.version), result.outcome, result.targetCount, result.publishedCount,
        )
    }

    private fun readEvent(payload: String): AiSummaryCreatedEvent {
        return try {
            jsonMapper.readValue(payload, AiSummaryCreatedEvent::class.java)
        } catch (exception: Exception) {
            throw InvalidAiEventMessageException("invalid ai summary created payload", exception)
        }
    }

    private fun elapsed(startedAt: Long): Duration = Duration.ofNanos(System.nanoTime() - startedAt)

    private companion object {
        val log = LoggerFactory.getLogger(AiSummaryCreatedKafkaListener::class.java)
    }
}
