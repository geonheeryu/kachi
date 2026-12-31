package me.rgunny.kachi.ai.config

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.context.LifecycleProperties

@DisplayName("StorySummaryConfig")
class StorySummaryConfigTest {

    private val config = StorySummaryConfig()

    @Test
    @DisplayName("프롬프트의 상한까지는 설정한 묶음 크기를 쓴다")
    fun acceptPromptLimit() {
        val policy = config.summaryRoundPolicy(AiTestFixture.storySummaryProperties(StorySummaryPrompt.MAX_ARTICLES))

        assertEquals(StorySummaryPrompt.MAX_ARTICLES, policy.maxArticlesPerStep)
    }

    @Test
    @DisplayName("제외와 재시작의 기준을 설정에서 옮긴다")
    fun mapFailureLimits() {
        val policy = config.summaryRoundPolicy(AiTestFixture.storySummaryProperties(maxArticlesPerLlmCall = 1))

        assertEquals(2, policy.singleFailureThreshold)
        assertEquals(4, policy.maxExclusionsPerRound)
        assertEquals(5, policy.maxConsecutiveRestarts)
    }

    @Test
    @DisplayName("묶음 크기가 0이거나 프롬프트의 상한보다 크면 조립에 실패한다")
    fun rejectOutOfRange() {
        assertFailsWith<IllegalArgumentException> { config.summaryRoundPolicy(AiTestFixture.storySummaryProperties(0)) }
        assertFailsWith<IllegalArgumentException> {
            config.summaryRoundPolicy(AiTestFixture.storySummaryProperties(StorySummaryPrompt.MAX_ARTICLES + 1))
        }
    }

    @Test
    @DisplayName("워커가 story를 맡는 기준을 설정에서 옮긴다")
    fun mapWorkerPolicy() {
        val policy = config.summaryWorkerPolicy(AiTestFixture.storySummaryProperties(), AiTestFixture.llmProperties())

        assertEquals(Duration.ofMinutes(3), policy.claimLease)
        assertEquals(Duration.ofMinutes(4), policy.maxClaimDuration)
        assertEquals(7, policy.maxStepsPerClaim)
        assertEquals(Duration.ofMinutes(1), policy.retry.baseDelay)
        assertEquals(Duration.ofMinutes(10), policy.retry.maxDelay)
    }

    @Test
    @DisplayName("맡은 시한이나 이어 맡는 시간이 후보의 timeout을 모두 더한 값(30초) 이하면 조립에 실패한다")
    fun rejectClaimShorterThanCandidates() {
        val sum = Duration.ofSeconds(30)
        val invalid = listOf(
            AiTestFixture.summaryWorkerProperties(claimLease = sum),
            AiTestFixture.summaryWorkerProperties(maxClaimDuration = sum)
        )

        invalid.forEach { worker ->
            assertFailsWith<IllegalArgumentException> {
                config.summaryWorkerPolicy(AiTestFixture.storySummaryProperties(worker = worker), AiTestFixture.llmProperties())
            }
        }
        config.summaryWorkerPolicy(
            AiTestFixture.storySummaryProperties(
                worker = AiTestFixture.summaryWorkerProperties(claimLease = sum.plusMillis(1), maxClaimDuration = sum.plusMillis(1))
            ),
            AiTestFixture.llmProperties()
        )
    }

    @Test
    @DisplayName("종료 유예가 Spring의 종료 단계 상한 이상이면 조립에 실패한다")
    fun rejectGraceBeyondShutdownPhase() {
        val lifecycle = LifecycleProperties().apply { timeoutPerShutdownPhase = Duration.ofSeconds(30) }
        val worker = AiTestFixture.summaryWorkerProperties(shutdownGrace = Duration.ofSeconds(30))

        assertFailsWith<IllegalArgumentException> {
            config.storySummaryWorkerSettings(AiTestFixture.storySummaryProperties(worker = worker), lifecycle)
        }
        assertEquals(
            Duration.ofSeconds(20),
            config.storySummaryWorkerSettings(AiTestFixture.storySummaryProperties(), lifecycle).shutdownGrace
        )
    }
}
