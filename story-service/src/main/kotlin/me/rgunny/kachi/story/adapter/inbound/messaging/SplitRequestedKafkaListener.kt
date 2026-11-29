package me.rgunny.kachi.story.adapter.inbound.messaging

import io.micrometer.core.instrument.MeterRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.contract.AiStorySplitRequestedEvent
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidSplitRequestedMessageException
import me.rgunny.kachi.story.application.port.inbound.split.HandleSplitRequestUseCase
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestCommand
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestResult
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.messaging.handler.annotation.Payload
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

/**
 * ai.story.split-requested Kafka 인입 adapter.
 *
 * 계약을 읽어 분리 요청 명령으로 바꾸고 판정과 저장은 유스케이스에 맡긴다.
 * 읽을 수 없는 요청만 [InvalidSplitRequestedMessageException]으로 던지고, 그 밖의 실패는 그대로 던져 같은 레코드를 다시 처리하게 한다.
 * 처리 결과는 counter `kachi.story.split.auto`에 요청 단위로 센다.
 */
@Component
@ConditionalOnProperty(prefix = "kachi.story.consumer.split-request", name = ["enabled"], havingValue = "true")
class SplitRequestedKafkaListener(
    private val handleSplitRequestUseCase: HandleSplitRequestUseCase,
    private val jsonMapper: JsonMapper,
    private val meterRegistry: MeterRegistry
) {

    @KafkaListener(
        topics = ["\${kachi.story.consumer.split-request.topic}"],
        groupId = "\${kachi.story.consumer.split-request.group-id}",
        containerFactory = "splitRequestKafkaListenerContainerFactory",
        concurrency = "\${kachi.story.consumer.concurrency}",
        properties = [
            "auto.offset.reset=\${kachi.story.consumer.auto-offset-reset}",
            "max.poll.records=\${kachi.story.consumer.max-poll-records}"
        ]
    )
    fun consume(@Payload payload: String) = runBlocking {
        val command = readCommand(payload)

        val result = try {
            handleSplitRequestUseCase.handle(command)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw retrying(command, exception)
        }

        count(result)
        log.info(
            "story split request consumed requestId={} storyId={} newStoryId={} moved={} rejected={} replayed={}",
            command.requestId,
            command.storyId.value,
            result.newStoryId?.value,
            result.movedArticleCount,
            result.rejectedArticleCounts,
            result.replayed
        )
    }

    private fun readCommand(payload: String): HandleSplitRequestCommand {
        // 예외 없이 null로 읽히는 JSON 리터럴 null
        val event: AiStorySplitRequestedEvent? = try {
            jsonMapper.readValue(payload, AiStorySplitRequestedEvent::class.java)
        } catch (exception: JacksonException) {
            throw InvalidSplitRequestedMessageException("invalid ai story split requested payload", exception)
        }
        if (event == null) {
            throw InvalidSplitRequestedMessageException("ai story split requested payload is null")
        }

        return SplitRequestedEventMapper.toCommand(event)
    }

    /**
     * 같은 레코드를 다시 처리하게 될 실패를 남긴다.
     */
    private fun retrying(command: HandleSplitRequestCommand, exception: Exception): Exception {
        log.warn(
            "story split request failed and will be retried requestId={} storyId={}",
            command.requestId,
            command.storyId.value,
            exception
        )

        return exception
    }

    private fun count(result: HandleSplitRequestResult) {
        if (result.replayed) {
            increment(OUTCOME_REPLAYED, REASON_NONE)
            return
        }

        if (result.newStoryId != null) {
            increment(OUTCOME_ACCEPTED, REASON_NONE)
        }
        result.rejectedArticleCounts.keys.forEach { increment(OUTCOME_REJECTED, it.name) }
    }

    private fun increment(outcome: String, reason: String) {
        meterRegistry.counter(METRIC_NAME, "outcome", outcome, "reason", reason).increment()
    }

    private companion object {
        val log = LoggerFactory.getLogger(SplitRequestedKafkaListener::class.java)

        const val METRIC_NAME = "kachi.story.split.auto"
        const val OUTCOME_ACCEPTED = "accepted"
        const val OUTCOME_REJECTED = "rejected"
        const val OUTCOME_REPLAYED = "replayed"
        const val REASON_NONE = "none"
    }
}
