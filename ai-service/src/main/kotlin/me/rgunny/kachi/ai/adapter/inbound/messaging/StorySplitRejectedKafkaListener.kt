package me.rgunny.kachi.ai.adapter.inbound.messaging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.inbound.messaging.exception.InvalidStoryEventMessageException
import me.rgunny.kachi.ai.adapter.monitoring.StorySplitMetrics
import me.rgunny.kachi.ai.application.port.inbound.story.RejectStorySplitUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitCommand
import me.rgunny.kachi.story.contract.StorySplitRejectedEvent
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * story.split-rejected Kafka 인입 adapter.
 *
 * 계약을 읽어 분리 거절 명령으로 바꾸고 기사를 되돌리는 일은 유스케이스에 맡긴다.
 * 메시지 자체의 결함은 [InvalidStoryEventMessageException]으로 던지고, 그 밖의 실패는 그대로 던진다.
 */
@Component
class StorySplitRejectedKafkaListener(
    private val rejectStorySplitUseCase: RejectStorySplitUseCase,
    private val jsonMapper: JsonMapper,
    private val metrics: StorySplitMetrics
) {

    @KafkaListener(
        topics = ["\${kachi.ai.consumer.topics.story-split-rejected}"],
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
            rejectStorySplitUseCase.reject(command)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw retrying(command, exception)
        }
        if (result.returnedCount > 0) {
            metrics.recordRejected(command.reason)
        }

        log.info(
            "story split rejection consumed storyId={} requestId={} reason={} returned={}",
            command.storyId.value,
            command.requestId,
            command.reason,
            result.returnedCount
        )
    }

    private fun retrying(command: RejectStorySplitCommand, exception: Exception): Exception {
        log.warn(
            "story split rejection failed and will be retried storyId={} requestId={}",
            command.storyId.value,
            command.requestId,
            exception
        )

        return exception
    }

    private fun readCommand(payload: String): RejectStorySplitCommand {
        return try {
            StoryEventMapper.toRejectCommand(jsonMapper.readValue(payload, StorySplitRejectedEvent::class.java))
        } catch (exception: IllegalArgumentException) {
            throw InvalidStoryEventMessageException("invalid story split rejected event", exception)
        } catch (exception: Exception) {
            throw InvalidStoryEventMessageException("invalid story split rejected payload", exception)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(StorySplitRejectedKafkaListener::class.java)
    }
}
