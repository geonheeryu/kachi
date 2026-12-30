package me.rgunny.kachi.story.fake

import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxPublisherPort
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType

/**
 * 발행 시도를 기록하고 지정한 예외를 던지는 fake.
 */
class FakeStoryOutboxPublisherPort : StoryOutboxPublisherPort {
    val published: MutableList<StoryOutbox> = mutableListOf()
    var failure: Throwable? = null

    /** 이 종류의 발행에만 던지는 예외. */
    val failuresByType: MutableMap<StoryOutboxEventType, Throwable> = mutableMapOf()

    override suspend fun publish(outbox: StoryOutbox) {
        published.add(outbox)

        (failuresByType[outbox.eventType] ?: failure)?.let { throw it }
    }
}
