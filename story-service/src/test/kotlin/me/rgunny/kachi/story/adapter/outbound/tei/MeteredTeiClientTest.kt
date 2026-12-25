package me.rgunny.kachi.story.adapter.outbound.tei

import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.adapter.monitoring.StoryMetricContract
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.exception.InferenceException
import me.rgunny.kachi.story.config.InferenceCircuitBreakerProperties
import me.rgunny.kachi.story.config.InferenceConfig
import me.rgunny.kachi.story.domain.inference.InferenceFailure
import me.rgunny.kachi.story.domain.inference.InferenceFailureCode
import me.rgunny.kachi.story.domain.inference.InferenceTarget
import me.rgunny.kachi.story.fake.FakeTeiClient
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * [MeteredTeiClient]가 위임 결과를 바꾸지 않고 호출 결과와 시간을 기록하는지 보는 단위 테스트.
 */
@DisplayName("MeteredTeiClient")
class MeteredTeiClientTest {
    private val registry = SimpleMeterRegistry()
    private val metrics = StoryMetrics(registry)
    private val delegate = FakeTeiClient()

    @Test
    @DisplayName("embed는 위임 대상의 벡터를 그대로 돌려주고 성공을 기록한다")
    fun recordSuccessfulEmbed() = runBlocking {
        val expected = FakeTeiClient().embed(TEXTS)

        val vectors = metered(InferenceTarget.EMBEDDING).embed(TEXTS)

        assertEquals(expected.map { it.toList() }, vectors.map { it.toList() })
        assertEquals(1.0, callCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_SUCCESS, StoryMetricContract.CALL_FAILURE_CODE_NONE))
        assertEquals(1L, durationCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_SUCCESS))
    }

    @Test
    @DisplayName("rerank는 위임 대상의 점수를 그대로 돌려주고 성공을 기록한다")
    fun recordSuccessfulRerank() = runBlocking {
        val scores = metered(InferenceTarget.JUDGE).rerank("a", TEXTS)

        assertEquals(listOf(1.0, 0.25), scores)
        assertEquals(1.0, callCount(InferenceTarget.JUDGE, StoryMetricContract.CALL_SUCCESS, StoryMetricContract.CALL_FAILURE_CODE_NONE))
        assertEquals(1L, durationCount(InferenceTarget.JUDGE, StoryMetricContract.CALL_SUCCESS))
    }

    @Test
    @DisplayName("추론 실패는 같은 예외를 던지고 그 코드를 failure_code로 기록한다")
    fun recordFailureCode() = runBlocking {
        val failure = failure(InferenceFailureCode.INFERENCE_TIMEOUT)
        delegate.failures += failure

        val error = assertFailsWith<InferenceException> { metered(InferenceTarget.EMBEDDING).embed(TEXTS) }

        assertSame(failure, error)
        assertEquals(1.0, callCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_FAILED, "INFERENCE_TIMEOUT"))
        assertEquals(1L, durationCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_FAILED))
    }

    @Test
    @DisplayName("서킷이 막은 실패는 not_permitted로 기록한다")
    fun recordNotPermitted() = runBlocking {
        delegate.failures += failure(InferenceFailureCode.INFERENCE_NOT_PERMITTED)

        assertFailsWith<InferenceException> { metered(InferenceTarget.EMBEDDING).embed(TEXTS) }

        assertEquals(
            1.0,
            callCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_NOT_PERMITTED, "INFERENCE_NOT_PERMITTED")
        )
    }

    @Test
    @DisplayName("가드의 바깥을 감싸면 서킷이 막은 호출을 위임 대상 호출 없이 not_permitted로 기록한다")
    fun recordNotPermittedThroughGuard() = runBlocking {
        val guarded = GuardedTeiClient(delegate = delegate, target = InferenceTarget.EMBEDDING, circuitBreaker = circuitBreaker())
        val client = MeteredTeiClient(delegate = guarded, target = InferenceTarget.EMBEDDING, metrics = metrics)
        repeat(2) { delegate.failures += failure(InferenceFailureCode.INFERENCE_TIMEOUT) }
        repeat(2) { assertFailsWith<InferenceException> { client.embed(TEXTS) } }

        val blocked = assertFailsWith<InferenceException> { client.embed(TEXTS) }

        assertEquals(InferenceFailureCode.INFERENCE_NOT_PERMITTED, blocked.failure.code)
        assertEquals(2, delegate.embedCallCount)
        assertEquals(2.0, callCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_FAILED, "INFERENCE_TIMEOUT"))
        assertEquals(
            1.0,
            callCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_NOT_PERMITTED, "INFERENCE_NOT_PERMITTED")
        )
    }

    @Test
    @DisplayName("추론 실패가 아닌 예외는 같은 예외를 던지고 INFERENCE_UNKNOWN_ERROR로 기록한다")
    fun recordUnknownFailure() = runBlocking {
        val failure = IllegalStateException("broken")
        delegate.failures += failure

        val error = assertFailsWith<IllegalStateException> { metered(InferenceTarget.JUDGE).rerank("a", TEXTS) }

        assertSame(failure, error)
        assertEquals(1.0, callCount(InferenceTarget.JUDGE, StoryMetricContract.CALL_FAILED, "INFERENCE_UNKNOWN_ERROR"))
    }

    @Test
    @DisplayName("취소는 기록하지 않고 그대로 던진다")
    fun propagateCancellationWithoutRecording() = runBlocking {
        delegate.failures += CancellationException("shutting down")

        assertFailsWith<CancellationException> { metered(InferenceTarget.EMBEDDING).embed(TEXTS) }

        assertEquals(0.0, totalCallCount())
        assertTrue(registry.find(StoryMetricContract.INFERENCE_CALL_DURATION).timers().isEmpty())
    }

    @Test
    @DisplayName("info는 위임 대상의 응답을 돌려주고 기록하지 않는다")
    fun skipInfo() = runBlocking {
        val info = metered(InferenceTarget.EMBEDDING).info()

        assertSame(delegate.info, info)
        assertEquals(1, delegate.infoCallCount)
        assertEquals(0.0, totalCallCount())
    }

    @Test
    @DisplayName("호출 전에 자기 역할의 성공과 실패 코드마다 counter가 0으로 있다")
    fun registerCountersBeforeFirstCall() {
        metered(InferenceTarget.EMBEDDING)

        assertEquals(0.0, callCount(InferenceTarget.EMBEDDING, StoryMetricContract.CALL_SUCCESS, StoryMetricContract.CALL_FAILURE_CODE_NONE))
        InferenceFailureCode.entries.forEach { code ->
            val result = if (code == InferenceFailureCode.INFERENCE_NOT_PERMITTED) StoryMetricContract.CALL_NOT_PERMITTED else StoryMetricContract.CALL_FAILED
            assertEquals(0.0, callCount(InferenceTarget.EMBEDDING, result, code.name), code.name)
        }
        assertEquals(InferenceFailureCode.entries.size + 1, registry.get(StoryMetricContract.INFERENCE_CALL).counters().size)
        assertNull(callCount(InferenceTarget.JUDGE, StoryMetricContract.CALL_SUCCESS, StoryMetricContract.CALL_FAILURE_CODE_NONE))
    }

    private fun metered(target: InferenceTarget): MeteredTeiClient {
        return MeteredTeiClient(delegate = delegate, target = target, metrics = metrics)
    }

    private fun failure(code: InferenceFailureCode): InferenceException {
        return InferenceException(InferenceFailure(code = code, target = InferenceTarget.EMBEDDING))
    }

    private fun callCount(target: InferenceTarget, result: String, failureCode: String): Double? {
        return registry.find(StoryMetricContract.INFERENCE_CALL)
            .tags(
                StoryMetricContract.TAG_TARGET, target.name,
                StoryMetricContract.TAG_RESULT, result,
                StoryMetricContract.TAG_FAILURE_CODE, failureCode
            )
            .counter()
            ?.count()
    }

    private fun totalCallCount(): Double {
        return registry.get(StoryMetricContract.INFERENCE_CALL).counters().sumOf { it.count() }
    }

    private fun durationCount(target: InferenceTarget, result: String): Long? {
        return registry.find(StoryMetricContract.INFERENCE_CALL_DURATION)
            .tags(StoryMetricContract.TAG_TARGET, target.name, StoryMetricContract.TAG_RESULT, result)
            .timer()
            ?.count()
    }

    /** 두 번의 실패로 열리는 좁은 창의 서킷 브레이커. */
    private fun circuitBreaker(): CircuitBreaker {
        val config = InferenceConfig().circuitBreakerConfig(
            InferenceCircuitBreakerProperties(
                slidingWindowSize = 2,
                minimumNumberOfCalls = 2,
                failureRateThreshold = 50f,
                slowCallRateThreshold = 100f,
                waitDurationInOpenState = Duration.ofHours(1),
                permittedNumberOfCallsInHalfOpenState = 1
            ),
            slowCallDurationThreshold = Duration.ofSeconds(8)
        )

        return CircuitBreaker.of("tei-metered-test", config)
    }

    private companion object {
        val TEXTS = listOf("a", "b")
    }
}
