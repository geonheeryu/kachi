package me.rgunny.kachi.ai.adapter.inbound.messaging

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.adapter.inbound.messaging.exception.InvalidStoryEventMessageException
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.StorySplitMetrics
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import me.rgunny.kachi.ai.fake.RecordingRejectStorySplitUseCase
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

@DisplayName("StorySplitRejectedKafkaListener")
class StorySplitRejectedKafkaListenerTest {

    private val useCase = RecordingRejectStorySplitUseCase()
    private val registry = SimpleMeterRegistry()
    private val listener = StorySplitRejectedKafkaListener(
        rejectStorySplitUseCase = useCase,
        jsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build(),
        metrics = StorySplitMetrics(registry)
    )

    private fun payload(schemaVersion: Int = 1): String {
        return """
            {"schemaVersion":$schemaVersion,
             "storyId":"${AiTestFixture.STORY_ID.value}",
             "requestId":"${AiTestFixture.SPLIT_REQUEST_ID}",
             "newsIds":["${AiTestFixture.NEWS_ID}"],"reason":"TOO_SIMILAR",
             "rejectedAt":"2026-06-03T00:00:00Z"}
        """.trimIndent()
    }

    @Test
    @DisplayName("계약 payload를 명령으로 바꿔 유스케이스에 넘긴다")
    fun consumeValidPayload() {
        listener.consume(payload())

        val command = useCase.commands.single()
        assertEquals(AiTestFixture.STORY_ID, command.storyId)
        assertEquals(AiTestFixture.SPLIT_REQUEST_ID, command.requestId)
        assertEquals(SplitRejectionReason.TOO_SIMILAR, command.reason)
    }

    @Test
    @DisplayName("기사를 돌려받은 거절만 사유별로 세고, 다시 전달된 거절은 세지 않는다")
    fun countRejectedRequests() {
        listener.consume(payload())
        useCase.returnedCount = 0
        listener.consume(payload())

        val counter = registry.get(AiMetricContract.STORY_SPLIT_RESOLVED)
            .tag(AiMetricContract.TAG_REASON, SplitRejectionReason.TOO_SIMILAR.name)
            .counter()
        assertEquals(1.0, counter.count())
    }

    @Test
    @DisplayName("계약에 맞지 않는 payload는 재시도 불가 예외로 바꾼다")
    fun rejectInvalidPayload() {
        assertFailsWith<InvalidStoryEventMessageException> { listener.consume("not-json") }
        assertFailsWith<InvalidStoryEventMessageException> { listener.consume(payload(schemaVersion = 9)) }
        assertTrue(useCase.commands.isEmpty())
    }

    @Test
    @DisplayName("유스케이스 실패는 그대로 던진다")
    fun rethrowUseCaseFailure() {
        useCase.failure = IllegalStateException("mongo down")

        assertFailsWith<IllegalStateException> { listener.consume(payload()) }
    }
}
