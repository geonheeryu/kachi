package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.contract.AiStoryArticlesExcludedEvent
import me.rgunny.kachi.notification.routing.application.port.inbound.problem.RouteExclusionNotificationUseCase
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import me.rgunny.kachi.notification.routing.exception.routing.RoutingJobTransitionConflictException
import me.rgunny.kachi.notification.routing.adapter.monitoring.NotificationRoutingMetrics
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Duration

/**
 * ai.story.articles-excluded Kafka 인입 adapter.
 */
@Component
class AiStoryArticlesExcludedKafkaListener(
    private val routeExclusionNotificationUseCase: RouteExclusionNotificationUseCase,
    private val jsonMapper: JsonMapper,
    private val metrics: NotificationRoutingMetrics,
) {

    @KafkaListener(
        topics = ["\${kachi.notification.routing.topics.story-articles-excluded}"],
        groupId = "\${kachi.notification.routing.group-id}",
        containerFactory = "notificationRoutingKafkaListenerContainerFactory",
        properties = ["auto.offset.reset=\${kachi.notification.routing.auto-offset-reset}"],
    )
    fun consume(@Payload payload: String) = runBlocking {
        val startedAt = System.nanoTime()
        val command = try {
            AiStoryArticlesExcludedEventMapper.toCommand(readEvent(payload))
        } catch (exception: InvalidAiEventMessageException) {
            metrics.recordInvalidRoutingMessage(RoutingJobKind.EXCLUSION, elapsed(startedAt))
            throw exception
        } catch (exception: Exception) {
            metrics.recordInvalidRoutingMessage(RoutingJobKind.EXCLUSION, elapsed(startedAt))
            throw InvalidAiEventMessageException("invalid ai story articles excluded event", exception)
        }

        val result = try {
            routeExclusionNotificationUseCase.routeExclusion(command)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: RoutingJobTransitionConflictException) {
            metrics.recordRoutingConflict(RoutingJobKind.EXCLUSION, elapsed(startedAt))
            throw exception
        } catch (exception: Exception) {
            metrics.recordRoutingFailure(RoutingJobKind.EXCLUSION, elapsed(startedAt))
            throw exception
        }
        metrics.recordRouting(RoutingJobKind.EXCLUSION, result, elapsed(startedAt))

        log.info(
            "ai story article exclusion routed storyId={} cutSeq={} outcome={} targets={} published={}",
            command.storyId, command.cutSeq, result.outcome, result.targetCount, result.publishedCount,
        )
    }

    private fun readEvent(payload: String): AiStoryArticlesExcludedEvent {
        return try {
            jsonMapper.readValue(payload, AiStoryArticlesExcludedEvent::class.java)
        } catch (exception: Exception) {
            throw InvalidAiEventMessageException("invalid ai story articles excluded payload", exception)
        }
    }

    private fun elapsed(startedAt: Long): Duration = Duration.ofNanos(System.nanoTime() - startedAt)

    private companion object {
        val log = LoggerFactory.getLogger(AiStoryArticlesExcludedKafkaListener::class.java)
    }
}
