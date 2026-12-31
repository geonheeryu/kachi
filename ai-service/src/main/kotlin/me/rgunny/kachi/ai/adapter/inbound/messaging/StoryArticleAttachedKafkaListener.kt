package me.rgunny.kachi.ai.adapter.inbound.messaging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.inbound.messaging.exception.InvalidStoryEventMessageException
import me.rgunny.kachi.ai.application.port.inbound.story.RecordStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleCommand
import me.rgunny.kachi.story.contract.StoryArticleAttachedEvent
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * story.article.attached 이벤트를 기사 기록 명령으로 바꿔 유스케이스에 넘기는 Kafka 인입 adapter.
 */
@Component
class StoryArticleAttachedKafkaListener(
    private val recordStoryArticleUseCase: RecordStoryArticleUseCase,
    private val jsonMapper: JsonMapper
) {

    @KafkaListener(
        topics = ["\${kachi.ai.consumer.topics.story-article-attached}"],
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
            recordStoryArticleUseCase.record(command)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw retrying(command, exception)
        }

        log.info(
            "story article consumed newsId={} storyId={} replayed={}",
            command.newsId,
            result.storyId.value,
            result.replayed
        )
    }

    private fun retrying(command: RecordStoryArticleCommand, exception: Exception): Exception {
        log.warn(
            "story article record failed and will be retried newsId={} storyId={}",
            command.newsId,
            command.storyId.value,
            exception
        )

        return exception
    }

    private fun readCommand(payload: String): RecordStoryArticleCommand {
        return try {
            StoryEventMapper.toRecordCommand(jsonMapper.readValue(payload, StoryArticleAttachedEvent::class.java))
        } catch (exception: IllegalArgumentException) {
            throw InvalidStoryEventMessageException("invalid story article attached event", exception)
        } catch (exception: Exception) {
            throw InvalidStoryEventMessageException("invalid story article attached payload", exception)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(StoryArticleAttachedKafkaListener::class.java)
    }
}
