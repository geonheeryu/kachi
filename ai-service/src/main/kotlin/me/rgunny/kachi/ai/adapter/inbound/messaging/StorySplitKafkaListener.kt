package me.rgunny.kachi.ai.adapter.inbound.messaging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.inbound.messaging.exception.InvalidStoryEventMessageException
import me.rgunny.kachi.ai.adapter.monitoring.StorySplitMetrics
import me.rgunny.kachi.ai.application.port.inbound.story.ApplyStorySplitUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitCommand
import me.rgunny.kachi.story.contract.StorySplitEvent
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * story.split Kafka 인입 adapter.
 *
 * 계약을 읽어 분리 반영 명령으로 바꾸고 기사 이동은 유스케이스에 맡긴다.
 * 메시지 자체의 결함은 [InvalidStoryEventMessageException]으로 던지고, 그 밖의 실패는 그대로 던진다.
 */
@Component
class StorySplitKafkaListener(
    private val applyStorySplitUseCase: ApplyStorySplitUseCase,
    private val jsonMapper: JsonMapper,
    private val metrics: StorySplitMetrics
) {

    @KafkaListener(
        topics = ["\${kachi.ai.consumer.topics.story-split}"],
        groupId = "\${kachi.ai.consumer.group-id}",
        containerFactory = "storyEventKafkaListenerContainerFactory",
        concurrency = "\${kachi.ai.consumer.concurrency}",
        properties = [
            "auto.offset.reset=\${kachi.ai.consumer.auto-offset-reset}",
            "max.poll.records=\${kachi.ai.consumer.max-poll-records}"
        ]
    )
    fun consume(@Payload payload: String) = runBlocking {
        val command = readCommand(payload)

        val result = try {
            applyStorySplitUseCase.apply(command)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw retrying(command, exception)
        }
        metrics.recordAccepted(result.answeredRequestCount)

        log.info(
            "story split consumed storyId={} newStoryId={} arrivedStoryId={} moved={}",
            command.storyId.value,
            command.newStoryId.value,
            result.storyId.value,
            result.movedCount
        )
    }

    private fun retrying(command: ApplyStorySplitCommand, exception: Exception): Exception {
        log.warn(
            "story split apply failed and will be retried storyId={} newStoryId={}",
            command.storyId.value,
            command.newStoryId.value,
            exception
        )

        return exception
    }

    private fun readCommand(payload: String): ApplyStorySplitCommand {
        return try {
            StoryEventMapper.toSplitCommand(jsonMapper.readValue(payload, StorySplitEvent::class.java))
        } catch (exception: IllegalArgumentException) {
            throw InvalidStoryEventMessageException("invalid story split event", exception)
        } catch (exception: Exception) {
            throw InvalidStoryEventMessageException("invalid story split payload", exception)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(StorySplitKafkaListener::class.java)
    }
}
