package me.rgunny.kachi.story.adapter.inbound.messaging

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Clock
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.contract.CollectorNewsCollectedEvent
import me.rgunny.kachi.collector.contract.CollectorNewsSource
import me.rgunny.kachi.story.adapter.inbound.messaging.exception.InvalidNewsCollectedMessageException
import me.rgunny.kachi.story.adapter.monitoring.StoryMetricContract
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.exception.CandidateIndexException
import me.rgunny.kachi.story.application.exception.InferenceException
import me.rgunny.kachi.story.application.exception.StoryAssemblyErrorCode
import me.rgunny.kachi.story.application.exception.StoryAssemblyException
import me.rgunny.kachi.story.domain.ArticleSource
import me.rgunny.kachi.story.domain.index.CandidateIndexFailure
import me.rgunny.kachi.story.domain.index.CandidateIndexFailureCode
import me.rgunny.kachi.story.domain.inference.InferenceFailure
import me.rgunny.kachi.story.domain.inference.InferenceFailureCode
import me.rgunny.kachi.story.domain.inference.InferenceTarget
import me.rgunny.kachi.story.fake.FakeAssembleStoryUseCase
import me.rgunny.kachi.story.fixture.StoryTestFixture.NEWS_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.CLOCK
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

/**
 * listener가 payload를 명령으로 바꾸는 것, 실패를 재시도 여부로 가르는 것, 소비 결과를 counter로 세는 것을 보는 테스트.
 *
 * Kafka는 없고 listener 메서드를 직접 부른다.
 */
@DisplayName("NewsCollectedKafkaListener")
class NewsCollectedKafkaListenerTest {
    private val jsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()
    private val useCase = FakeAssembleStoryUseCase()
    private val registry = SimpleMeterRegistry()
    private val listener = NewsCollectedKafkaListener(
        assembleStoryUseCase = useCase,
        jsonMapper = jsonMapper,
        metrics = StoryMetrics(registry),
        clock = Clock.offset(CLOCK, ASSEMBLY_DELAY)
    )

    @Test
    @DisplayName("계약 payload를 붙일 기사 명령으로 바꿔 유스케이스에 넘긴다")
    fun consumeValidPayload() {
        listener.consume(jsonMapper.writeValueAsString(event()))

        val command = useCase.commands.single()
        assertEquals(NEWS_ID, command.newsId)
        assertEquals(ArticleSource.NAVER, command.source)
        assertEquals("NVIDIA 실적 발표", command.title)
    }

    @Test
    @DisplayName("읽을 수 없는 payload는 재시도하지 않는 예외다")
    fun rejectMalformedPayload() {
        assertFailsWith<InvalidNewsCollectedMessageException> { listener.consume("{not json") }
        assertFailsWith<InvalidNewsCollectedMessageException> { listener.consume("""{"schemaVersion":1}""") }

        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("지원하지 않는 schemaVersion은 재시도하지 않는 예외다")
    fun rejectUnsupportedSchemaVersion() {
        val payload = jsonMapper.writeValueAsString(event(schemaVersion = CollectorNewsCollectedEvent.CURRENT_SCHEMA_VERSION + 1))

        val error = assertFailsWith<InvalidNewsCollectedMessageException> { listener.consume(payload) }

        assertIs<IllegalArgumentException>(error.cause)
        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("추론 서버가 기사 텍스트를 거부한 실패는 재시도하지 않는 예외로 바꾼다")
    fun rejectInputAttributedInferenceFailure() {
        val cause = InferenceException(InferenceFailure(code = InferenceFailureCode.INFERENCE_INPUT_INVALID, target = InferenceTarget.EMBEDDING))
        useCase.failure = cause

        val error = assertFailsWith<InvalidNewsCollectedMessageException> { listener.consume(jsonMapper.writeValueAsString(event())) }

        assertSame(cause, error.cause)
    }

    @ParameterizedTest
    @EnumSource(value = InferenceFailureCode::class, names = ["INFERENCE_INPUT_EMPTY", "INFERENCE_PAYLOAD_TOO_LARGE", "INFERENCE_INPUT_INVALID"], mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("기사 탓이 아닌 추론 실패는 그대로 던져 같은 레코드를 다시 처리하게 한다")
    fun propagateOtherInferenceFailures(code: InferenceFailureCode) {
        val cause = InferenceException(InferenceFailure(code = code, target = InferenceTarget.EMBEDDING))
        useCase.failure = cause

        val error = assertFailsWith<InferenceException> { listener.consume(jsonMapper.writeValueAsString(event())) }

        assertSame(cause, error)
    }

    @Test
    @DisplayName("색인 실패와 경합 상한 초과는 그대로 던진다")
    fun propagateIndexAndAssemblyFailures() {
        val payload = jsonMapper.writeValueAsString(event())

        useCase.failure = CandidateIndexException(CandidateIndexFailure(code = CandidateIndexFailureCode.INDEX_REQUEST_REJECTED))
        assertFailsWith<CandidateIndexException> { listener.consume(payload) }

        useCase.failure = StoryAssemblyException(StoryAssemblyErrorCode.ASSEMBLY_CONFLICT_EXHAUSTED)
        assertFailsWith<StoryAssemblyException> { listener.consume(payload) }
    }

    @Test
    @DisplayName("코루틴 취소는 그대로 전파한다")
    fun propagateCancellation() {
        useCase.failure = CancellationException("shutting down")

        assertFailsWith<CancellationException> { listener.consume(jsonMapper.writeValueAsString(event())) }
    }

    @Test
    @DisplayName("조립 결과를 판정의 result로 세고 story의 기사 수를 기록한다")
    fun recordAssemblyResult() {
        listener.consume(jsonMapper.writeValueAsString(event()))

        assertEquals(1.0, assemblyCount(StoryMetricContract.ASSEMBLY_NEW_STORY))
        assertEquals(1, registry.get(StoryMetricContract.ASSEMBLY_STORY_ARTICLES).summary().count())
    }

    @Test
    @DisplayName("기사의 수집 시각부터 조립을 마친 시각까지의 시간을 기록한다")
    fun recordAssemblyDelay() {
        listener.consume(jsonMapper.writeValueAsString(event()))

        val delay = registry.get(StoryMetricContract.ASSEMBLY_DELAY).timer()
        assertEquals(1, delay.count())
        assertEquals(ASSEMBLY_DELAY.toSeconds().toDouble(), delay.totalTime(TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("재전달 결과는 replayed로 세고 기사 수와 시간을 기록하지 않는다")
    fun recordReplayedResult() {
        useCase.replayed = true
        useCase.storyArticleCount = null

        listener.consume(jsonMapper.writeValueAsString(event()))

        assertEquals(1.0, assemblyCount(StoryMetricContract.ASSEMBLY_REPLAYED))
        assertEquals(0.0, assemblyCount(StoryMetricContract.ASSEMBLY_NEW_STORY))
        assertEquals(0, registry.get(StoryMetricContract.ASSEMBLY_STORY_ARTICLES).summary().count())
        assertEquals(0, registry.get(StoryMetricContract.ASSEMBLY_DELAY).timer().count())
    }

    @Test
    @DisplayName("읽을 수 없는 payload는 invalid로 세고 유스케이스를 부르지 않는다")
    fun recordInvalidForUnreadablePayload() {
        assertFailsWith<InvalidNewsCollectedMessageException> { listener.consume("{not json") }

        assertEquals(1.0, assemblyCount(StoryMetricContract.ASSEMBLY_INVALID))
        assertEquals(0, useCase.commands.size)
    }

    @Test
    @DisplayName("추론 서버가 기사 텍스트를 거부한 실패는 invalid로 센다")
    fun recordInvalidForInputAttributedInferenceFailure() {
        useCase.failure = InferenceException(InferenceFailure(code = InferenceFailureCode.INFERENCE_INPUT_INVALID, target = InferenceTarget.EMBEDDING))

        assertFailsWith<InvalidNewsCollectedMessageException> { listener.consume(jsonMapper.writeValueAsString(event())) }

        assertEquals(1.0, assemblyCount(StoryMetricContract.ASSEMBLY_INVALID))
        assertEquals(0.0, assemblyCount(StoryMetricContract.ASSEMBLY_FAILED))
    }

    @Test
    @DisplayName("재시도로 넘어가는 실패는 시도마다 failed로 센다")
    fun recordFailedForRetriedFailure() {
        val payload = jsonMapper.writeValueAsString(event())
        useCase.failure = InferenceException(InferenceFailure(code = InferenceFailureCode.INFERENCE_TIMEOUT, target = InferenceTarget.EMBEDDING))

        assertFailsWith<InferenceException> { listener.consume(payload) }
        assertEquals(1.0, assemblyCount(StoryMetricContract.ASSEMBLY_FAILED))

        assertFailsWith<InferenceException> { listener.consume(payload) }
        assertEquals(2.0, assemblyCount(StoryMetricContract.ASSEMBLY_FAILED))
        assertEquals(0, registry.get(StoryMetricContract.ASSEMBLY_DELAY).timer().count())
    }

    @Test
    @DisplayName("코루틴 취소는 세지 않고 그대로 전파한다")
    fun propagateCancellationWithoutRecording() {
        useCase.failure = CancellationException("shutting down")

        assertFailsWith<CancellationException> { listener.consume(jsonMapper.writeValueAsString(event())) }

        assertEquals(0.0, registry.get(StoryMetricContract.ASSEMBLY).counters().sumOf { it.count() })
    }

    private fun event(
        schemaVersion: Int = CollectorNewsCollectedEvent.CURRENT_SCHEMA_VERSION
    ): CollectorNewsCollectedEvent {
        return CollectorNewsCollectedEvent(
            schemaVersion = schemaVersion,
            newsId = NEWS_ID.value.toString(),
            source = CollectorNewsSource.NAVER,
            title = "NVIDIA 실적 발표",
            excerpt = "엔비디아가 2분기 실적을 발표했다",
            url = "https://kachi.com/news/1",
            language = "ko",
            publishedAt = NOW.minus(Duration.ofHours(1)),
            collectedAt = NOW,
            matchedKeywords = listOf("nvidia")
        )
    }

    private fun assemblyCount(result: String): Double {
        return registry.get(StoryMetricContract.ASSEMBLY).tags(StoryMetricContract.TAG_RESULT, result).counter().count()
    }

    private companion object {
        val ASSEMBLY_DELAY: Duration = Duration.ofSeconds(42)
    }
}
