package me.rgunny.kachi.ai.config

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StorySummaryConfig")
class StorySummaryConfigTest {

    private val config = StorySummaryConfig()

    private fun properties(maxArticlesPerLlmCall: Int): StorySummaryProperties {
        return StorySummaryProperties(
            minNewArticles = 3,
            minInterval = Duration.ofMinutes(30),
            firstMaxWait = Duration.ofMinutes(10),
            maxWait = Duration.ofMinutes(60),
            maxArticlesPerLlmCall = maxArticlesPerLlmCall,
            exclusion = ArticleExclusionProperties(singleFailureThreshold = 2, maxPerRound = 4),
            maxConsecutiveRestarts = 5
        )
    }

    @Test
    @DisplayName("프롬프트의 상한까지는 설정한 묶음 크기를 쓴다")
    fun acceptPromptLimit() {
        val policy = config.summaryRoundPolicy(properties(StorySummaryPrompt.MAX_ARTICLES))

        assertEquals(StorySummaryPrompt.MAX_ARTICLES, policy.maxArticlesPerStep)
    }

    @Test
    @DisplayName("제외와 재시작의 기준을 설정에서 옮긴다")
    fun mapFailureLimits() {
        val policy = config.summaryRoundPolicy(properties(maxArticlesPerLlmCall = 1))

        assertEquals(2, policy.singleFailureThreshold)
        assertEquals(4, policy.maxExclusionsPerRound)
        assertEquals(5, policy.maxConsecutiveRestarts)
    }

    @Test
    @DisplayName("묶음 크기가 0이거나 프롬프트의 상한보다 크면 조립에 실패한다")
    fun rejectOutOfRange() {
        assertFailsWith<IllegalArgumentException> { config.summaryRoundPolicy(properties(0)) }
        assertFailsWith<IllegalArgumentException> {
            config.summaryRoundPolicy(properties(StorySummaryPrompt.MAX_ARTICLES + 1))
        }
    }
}
