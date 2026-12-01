package me.rgunny.kachi.story.adapter.inbound.messaging

import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import me.rgunny.kachi.ai.contract.AiStorySplitRequestedEvent
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidSplitRequestedMessageException
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestCommand
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.StoryId

/**
 * 분리 요청 이벤트 계약을 분리 요청 명령으로 옮기는 Mapper.
 *
 * 계약에 맞지 않는 값은 [InvalidSplitRequestedMessageException]으로 거부한다.
 */
object SplitRequestedEventMapper {

    fun toCommand(event: AiStorySplitRequestedEvent): HandleSplitRequestCommand {
        if (event.schemaVersion != AiStorySplitRequestedEvent.CURRENT_SCHEMA_VERSION) {
            throw InvalidSplitRequestedMessageException("unsupported ai story split requested schemaVersion=${event.schemaVersion}")
        }

        return try {
            HandleSplitRequestCommand(
                requestId = event.requestId,
                storyId = StoryId.of(UUID.fromString(event.storyId)),
                newsIds = event.newsIds.map { NewsId.of(UUID.fromString(it)) }
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw InvalidSplitRequestedMessageException("invalid ai story split requested event", exception)
        }
    }
}
