package me.rgunny.kachi.ai.adapter.inbound.messaging

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.adapter.inbound.messaging.exception.InvalidStoryEventMessageException
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.StorySplitMetrics
import me.rgunny.kachi.ai.fake.RecordingApplyStorySplitUseCase
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

@DisplayName("StorySplitKafkaListener")
class StorySplitKafkaListenerTest {

    private val useCase = RecordingApplyStorySplitUseCase()
    private val registry = SimpleMeterRegistry()
    private val listener = StorySplitKafkaListener(
        applyStorySplitUseCase = useCase,
        jsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build(),
        metrics = StorySplitMetrics(registry)
    )

    private fun payload(schemaVersion: Int = 1): String {
        return """
            {"schemaVersion":$schemaVersion,
             "storyId":"${AiTestFixture.STORY_ID.value}",
             "newStoryId":"${AiTestFixture.OTHER_STORY_ID.value}",
             "newsIds":["${AiTestFixture.NEWS_ID}"],
             "storyVersion":2,"storyKeywords":["NVIDIA"],"storyArticleCount":3,
             "newStoryVersion":0,"newStoryKeywords":["GPU"],"newStoryArticleCount":1,
             "splitAt":"2026-06-03T00:00:00Z"}
        """.trimIndent()
    }

    @Test
    @DisplayName("계약 payload를 명령으로 바꿔 유스케이스에 넘긴다")
    fun consumeValidPayload() {
        listener.consume(payload())

        val command = useCase.commands.single()
        assertEquals(AiTestFixture.STORY_ID, command.storyId)
        assertEquals(AiTestFixture.OTHER_STORY_ID, command.newStoryId)
        assertEquals(listOf(AiTestFixture.NEWS_ID), command.newsIds)
    }

    @Test
    @DisplayName("분리 요청에 답한 분리만 요청 수만큼 세고, 관리자가 나눈 분리는 세지 않는다")
    fun countAnsweredRequests() {
        listener.consume(payload())
        assertEquals(0.0, accepted())

        useCase.answeredRequestCount = 2
        listener.consume(payload())

        assertEquals(2.0, accepted())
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

    private fun accepted(): Double {
        return registry.get(AiMetricContract.STORY_SPLIT_RESOLVED)
            .tag(AiMetricContract.TAG_OUTCOME, AiMetricContract.SPLIT_ACCEPTED)
            .counter()
            .count()
    }
}
