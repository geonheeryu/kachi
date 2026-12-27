package me.rgunny.kachi.story.adapter.inbound.messaging

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.ai.contract.AiStorySplitRequestedEvent
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidSplitRequestedMessageException
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.port.inbound.split.model.HandleSplitRequestResult
import me.rgunny.kachi.story.domain.SplitRejectionReason
import me.rgunny.kachi.story.domain.StoryId
import me.rgunny.kachi.story.fake.RecordingHandleSplitRequestUseCase
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.newsId
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.kafka.annotation.KafkaListener
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

/**
 * listener가 payload를 명령으로 바꾸는 것, 읽을 수 없는 요청을 가르는 것, 결과를 counter로 세는 것을 보는 테스트.
 *
 * Kafka는 없고 listener 메서드를 직접 부른다.
 */
@DisplayName("SplitRequestedKafkaListener")
class SplitRequestedKafkaListenerTest {
    private val jsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()
    private val useCase = RecordingHandleSplitRequestUseCase()
    private val meterRegistry = SimpleMeterRegistry()
    private val listener = SplitRequestedKafkaListener(
        handleSplitRequestUseCase = useCase,
        jsonMapper = jsonMapper,
        metrics = StoryMetrics(meterRegistry)
    )

    @Test
    @DisplayName("계약 payload를 분리 요청 명령으로 바꿔 유스케이스에 넘긴다")
    fun consumeValidPayload() {
        useCase.result = accepted()

        listener.consume(jsonMapper.writeValueAsString(event()))

        val command = useCase.commands.single()
        assertEquals("request-1", command.requestId)
        assertEquals(STORY_ID, command.storyId)
        assertEquals(listOf(newsId(1), newsId(2)), command.newsIds)
    }

    @Test
    @DisplayName("JSON이 아니거나 필수 필드가 없는 payload는 읽을 수 없는 요청이다")
    fun rejectMalformedPayload() {
        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume("{not json") }
        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume("""{"schemaVersion":2}""") }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("payload가 JSON 리터럴 null이면 읽을 수 없는 요청이다")
    fun rejectNullPayload() {
        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume("null") }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("지원하지 않는 schemaVersion은 읽을 수 없는 요청이다")
    fun rejectUnsupportedSchemaVersion() {
        val payload = jsonMapper.writeValueAsString(event(schemaVersion = AiStorySplitRequestedEvent.CURRENT_SCHEMA_VERSION + 1))

        val error = assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume(payload) }

        assertEquals("unsupported ai story split requested schemaVersion=3", error.message)
        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("storyId나 newsIds의 값이 UUID가 아니면 읽을 수 없는 요청이다")
    fun rejectMalformedIds() {
        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume(jsonMapper.writeValueAsString(event(storyId = "story-1"))) }
        assertFailsWith<InvalidSplitRequestedMessageException> {
            listener.consume(jsonMapper.writeValueAsString(event(newsIds = listOf(newsId(1).value.toString(), "news-2"))))
        }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("newsIds에 null이 있으면 읽을 수 없는 요청이다")
    fun rejectNullNewsId() {
        val payload = """{"schemaVersion":2,"requestId":"request-1","storyId":"${STORY_ID.value}","newsIds":[null],"requestedAt":"2026-01-01T00:00:00Z"}"""

        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume(payload) }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("storyId가 null이면 읽을 수 없는 요청이다")
    fun rejectNullStoryId() {
        val payload = """{"schemaVersion":2,"requestId":"request-1","storyId":null,"newsIds":["${newsId(1).value}"],"requestedAt":"2026-01-01T00:00:00Z"}"""

        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume(payload) }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("requestId가 blank면 읽을 수 없는 요청이다")
    fun rejectBlankRequestId() {
        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume(jsonMapper.writeValueAsString(event(requestId = " "))) }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("newsIds가 비어 있으면 읽을 수 없는 요청이다")
    fun rejectEmptyNewsIds() {
        assertFailsWith<InvalidSplitRequestedMessageException> { listener.consume(jsonMapper.writeValueAsString(event(newsIds = emptyList()))) }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("유스케이스의 예외는 그대로 던지고 counter를 올리지 않는다")
    fun propagateUseCaseFailures() {
        val payload = jsonMapper.writeValueAsString(event())

        val illegalState = IllegalStateException("storage unavailable")
        useCase.failure = illegalState
        assertSame(illegalState, assertFailsWith<IllegalStateException> { listener.consume(payload) })

        val illegalArgument = IllegalArgumentException("unexpected")
        useCase.failure = illegalArgument
        assertSame(illegalArgument, assertFailsWith<IllegalArgumentException> { listener.consume(payload) })

        assertEquals(0.0, totalCount())
    }

    @Test
    @DisplayName("코루틴 취소는 그대로 전파한다")
    fun propagateCancellation() {
        useCase.failure = CancellationException("shutting down")

        assertFailsWith<CancellationException> { listener.consume(jsonMapper.writeValueAsString(event())) }
    }

    @Test
    @DisplayName("나눈 요청은 accepted를 하나 센다")
    fun countAccepted() {
        useCase.result = accepted()

        listener.consume(jsonMapper.writeValueAsString(event()))

        assertEquals(1.0, count(outcome = "accepted", reason = "none"))
        assertEquals(1.0, totalCount())
    }

    @Test
    @DisplayName("거절한 요청은 기사 수와 무관하게 사유마다 rejected를 하나씩 센다")
    fun countRejectedPerReason() {
        useCase.result = HandleSplitRequestResult(
            newStoryId = null,
            movedArticleCount = 0,
            rejectedArticleCounts = mapOf(SplitRejectionReason.TOO_SIMILAR to 3, SplitRejectionReason.NOT_IN_STORY to 2),
            replayed = false
        )

        listener.consume(jsonMapper.writeValueAsString(event()))

        assertEquals(1.0, count(outcome = "rejected", reason = "TOO_SIMILAR"))
        assertEquals(1.0, count(outcome = "rejected", reason = "NOT_IN_STORY"))
        assertEquals(2.0, totalCount())
    }

    @Test
    @DisplayName("분리와 NOT_IN_STORY 거절을 함께 낸 요청은 둘 다 센다")
    fun countAcceptedAndRejectedTogether() {
        useCase.result = accepted(rejectedArticleCounts = mapOf(SplitRejectionReason.NOT_IN_STORY to 1))

        listener.consume(jsonMapper.writeValueAsString(event()))

        assertEquals(1.0, count(outcome = "accepted", reason = "none"))
        assertEquals(1.0, count(outcome = "rejected", reason = "NOT_IN_STORY"))
        assertEquals(2.0, totalCount())
    }

    @Test
    @DisplayName("이미 처리한 요청은 replayed 하나만 센다")
    fun countReplayed() {
        useCase.result = HandleSplitRequestResult.replayed()

        listener.consume(jsonMapper.writeValueAsString(event()))
        listener.consume(jsonMapper.writeValueAsString(event()))

        assertEquals(2.0, count(outcome = "replayed", reason = "none"))
        assertEquals(2.0, totalCount())
    }

    @Test
    @DisplayName("요청을 받기 전에 outcome과 거절 사유마다 counter가 0으로 있다")
    fun registerCountersBeforeFirstRequest() {
        assertEquals(0.0, count(outcome = "accepted", reason = "none"))
        assertEquals(0.0, count(outcome = "replayed", reason = "none"))
        SplitRejectionReason.entries.forEach { reason ->
            assertEquals(0.0, count(outcome = "rejected", reason = reason.name), reason.name)
        }
    }

    @Test
    @DisplayName("분리 요청 전용 group-id와 topic을 읽고 나머지 consumer 값은 기사 소비자와 함께 쓴다")
    fun readDedicatedGroupId() {
        val annotation = SplitRequestedKafkaListener::class.java.getMethod("consume", String::class.java).getAnnotation(KafkaListener::class.java)

        assertEquals("\${kachi.story.consumer.split-request.group-id}", annotation.groupId)
        assertEquals(listOf("\${kachi.story.consumer.split-request.topic}"), annotation.topics.toList())
        assertEquals("splitRequestKafkaListenerContainerFactory", annotation.containerFactory)
        assertEquals("\${kachi.story.consumer.concurrency}", annotation.concurrency)
    }

    private fun count(outcome: String, reason: String): Double {
        return meterRegistry.get("kachi.story.split.auto").tags("outcome", outcome, "reason", reason).counter().count()
    }

    private fun totalCount(): Double {
        return meterRegistry.get("kachi.story.split.auto").counters().sumOf { it.count() }
    }

    private fun accepted(rejectedArticleCounts: Map<SplitRejectionReason, Int> = emptyMap()): HandleSplitRequestResult {
        return HandleSplitRequestResult(
            newStoryId = NEW_STORY_ID,
            movedArticleCount = 2,
            rejectedArticleCounts = rejectedArticleCounts,
            replayed = false
        )
    }

    private fun event(
        schemaVersion: Int = AiStorySplitRequestedEvent.CURRENT_SCHEMA_VERSION,
        requestId: String = "request-1",
        storyId: String = STORY_ID.value.toString(),
        newsIds: List<String> = listOf(newsId(1).value.toString(), newsId(2).value.toString())
    ): AiStorySplitRequestedEvent {
        return AiStorySplitRequestedEvent(
            schemaVersion = schemaVersion,
            requestId = requestId,
            storyId = storyId,
            newsIds = newsIds,
            requestedAt = NOW
        )
    }

    private companion object {
        val NEW_STORY_ID: StoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000002"))
    }
}
