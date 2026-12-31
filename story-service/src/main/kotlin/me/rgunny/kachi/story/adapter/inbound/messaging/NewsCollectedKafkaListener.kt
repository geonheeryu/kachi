package me.rgunny.kachi.story.adapter.inbound.messaging

import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.contract.CollectorNewsCollectedEvent
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidNewsCollectedMessageException
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.exception.InferenceException
import me.rgunny.kachi.story.application.port.inbound.assembly.AssembleStoryUseCase
import me.rgunny.kachi.story.application.port.inbound.assembly.model.AttachArticleCommand
import me.rgunny.kachi.story.domain.inference.InferenceFailureAttribution
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * collector.news.collected 이벤트를 기사 조립 명령으로 바꿔 유스케이스에 넘기는 Kafka 인입 adapter.
 */
@Component
class NewsCollectedKafkaListener(
    private val assembleStoryUseCase: AssembleStoryUseCase,
    private val jsonMapper: JsonMapper,
    private val metrics: StoryMetrics,
    private val clock: Clock
) {

    @KafkaListener(
        topics = ["\${kachi.story.consumer.topics.news-collected}"],
        groupId = "\${kachi.story.consumer.group-id}",
        containerFactory = "storyConsumerKafkaListenerContainerFactory",
        concurrency = "\${kachi.story.consumer.concurrency}",
        properties = [
            "auto.offset.reset=\${kachi.story.consumer.auto-offset-reset}",
            "max.poll.records=\${kachi.story.consumer.max-poll-records}"
        ]
    )
    fun consume(@Payload payload: String) = runBlocking {
        val command = try {
            readCommand(payload)
        } catch (exception: InvalidNewsCollectedMessageException) {
            metrics.recordInvalidAssemblyMessage()
            throw exception
        }

        val result = try {
            assembleStoryUseCase.assemble(command)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: InferenceException) {
            if (exception.failure.attribution == InferenceFailureAttribution.INPUT) {
                metrics.recordInvalidAssemblyMessage()
                throw InvalidNewsCollectedMessageException("news text rejected by inference server newsId=${command.newsId.value}", exception)
            }
            metrics.recordAssemblyFailure()
            throw retrying(command, exception)
        } catch (exception: Exception) {
            metrics.recordAssemblyFailure()
            throw retrying(command, exception)
        }

        metrics.recordAssembly(result, Duration.between(command.collectedAt, clock.instant()))
        log.debug(
            "collector news consumed newsId={} storyId={} decision={} replayed={}",
            result.newsId.value,
            result.storyId.value,
            result.decision::class.simpleName,
            result.replayed
        )
    }

    private fun retrying(command: AttachArticleCommand, exception: Exception): Exception {
        log.warn(
            "collector news assembly failed and will be retried newsId={} title={}",
            command.newsId.value,
            command.title,
            exception
        )

        return exception
    }

    private fun readCommand(payload: String): AttachArticleCommand {
        return try {
            NewsCollectedEventMapper.toCommand(jsonMapper.readValue(payload, CollectorNewsCollectedEvent::class.java))
        } catch (exception: IllegalArgumentException) {
            throw InvalidNewsCollectedMessageException("invalid collector news collected event", exception)
        } catch (exception: Exception) {
            throw InvalidNewsCollectedMessageException("invalid collector news collected payload", exception)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(NewsCollectedKafkaListener::class.java)
    }
}
