package me.rgunny.kachi.ai.application.service.story

import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.application.port.outbound.story.model.SummaryDueCondition
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StorySummaryPolicy")
class StorySummaryPolicyTest {

    private val now = AiTestFixture.NOW

    @Test
    @DisplayName("값의 하한과 상한을 검증한다")
    fun validateBounds() {
        assertFailsWith<IllegalArgumentException> { AiTestFixture.storySummaryPolicy(minNewArticles = 0) }
        assertFailsWith<IllegalArgumentException> { AiTestFixture.storySummaryPolicy(minInterval = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummaryPolicy(minInterval = Duration.ofMinutes(61), maxWait = Duration.ofMinutes(60))
        }
        assertFailsWith<IllegalArgumentException> { AiTestFixture.storySummaryPolicy(firstMaxWait = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.storySummaryPolicy(maxArticlesPerVersion = StorySummaryPrompt.MAX_ARTICLES + 1)
        }
    }

    @Test
    @DisplayName("버전이 없으면 미요약이 임계에 닿은 살아 있는 story만 즉시 요약 대상이다")
    fun requireImmediateSummaryAtThreshold() {
        val policy = AiTestFixture.storySummaryPolicy(minNewArticles = 2)
        val one = AiTestFixture.aiStory()
        val two = one.accept(listOf(AiKeyword.of("NVIDIA")), 2, now, now)

        assertFalse(policy.requiresImmediateSummary(one, now))
        assertTrue(policy.requiresImmediateSummary(two, now))
        assertFalse(policy.requiresImmediateSummary(two.mergeInto(AiTestFixture.OTHER_STORY_ID, now), now))
    }

    @Test
    @DisplayName("버전이 있으면 임계에 닿아도 최소 간격이 지나야 즉시 요약 대상이다")
    fun requireImmediateSummaryAfterInterval() {
        val policy = AiTestFixture.storySummaryPolicy(minNewArticles = 2, minInterval = Duration.ofMinutes(30))

        assertFalse(policy.requiresImmediateSummary(summarizedStory(now.minus(Duration.ofMinutes(29))), now))
        assertTrue(policy.requiresImmediateSummary(summarizedStory(now.minus(Duration.ofMinutes(30))), now))
    }

    @Test
    @DisplayName("버전이 없는 story는 첫 대기가, 버전이 있는 story는 대기 상한이 지나야 주기 작업의 대상이다")
    fun dueAfterWait() {
        val policy = AiTestFixture.storySummaryPolicy(
            minNewArticles = 3,
            firstMaxWait = Duration.ofMinutes(10),
            maxWait = Duration.ofMinutes(60)
        )

        assertFalse(policy.isDue(AiTestFixture.aiStory(attachedAt = now.minus(Duration.ofMinutes(9))), now))
        assertTrue(policy.isDue(AiTestFixture.aiStory(attachedAt = now.minus(Duration.ofMinutes(10))), now))
        assertFalse(policy.isDue(summarizedStory(now.minus(Duration.ofMinutes(59))), now))
        assertTrue(policy.isDue(summarizedStory(now.minus(Duration.ofMinutes(60))), now))
    }

    @Test
    @DisplayName("미요약이 임계에 닿은 story는 최소 간격만 지나면 주기 작업의 대상이다")
    fun dueAfterIntervalWhenFull() {
        val policy = AiTestFixture.storySummaryPolicy(minNewArticles = 2, minInterval = Duration.ofMinutes(30))

        assertFalse(policy.isDue(summarizedStory(now.minus(Duration.ofMinutes(29))), now))
        assertTrue(policy.isDue(summarizedStory(now.minus(Duration.ofMinutes(30))), now))
    }

    @Test
    @DisplayName("미요약 기사가 없거나 다른 story에 합쳐진 story는 주기 작업의 대상이 아니다")
    fun notDueWithoutPending() {
        val policy = AiTestFixture.storySummaryPolicy()
        val waited = AiTestFixture.aiStory(attachedAt = now.minus(Duration.ofHours(3)))

        assertFalse(policy.isDue(waited.summarized(1, null, now.minus(Duration.ofHours(2))), now))
        assertFalse(policy.isDue(waited.mergeInto(AiTestFixture.OTHER_STORY_ID, now), now))
    }

    @Test
    @DisplayName("주기 작업의 조건은 지금 시각에서 첫 대기, 대기 상한, 최소 간격을 뺀 시각이다")
    fun buildDueCondition() {
        val policy = AiTestFixture.storySummaryPolicy(
            minNewArticles = 3,
            minInterval = Duration.ofMinutes(30),
            firstMaxWait = Duration.ofMinutes(10),
            maxWait = Duration.ofMinutes(60)
        )

        assertEquals(
            SummaryDueCondition(
                firstWaitedSince = now.minus(Duration.ofMinutes(10)),
                waitedSince = now.minus(Duration.ofMinutes(60)),
                fullSince = now.minus(Duration.ofMinutes(30)),
                minNewArticles = 3
            ),
            policy.dueCondition(now)
        )
    }

    private fun summarizedStory(summarizedAt: Instant): AiStory {
        return AiTestFixture.aiStory(attachedAt = summarizedAt)
            .summarized(1, null, summarizedAt)
            .accept(listOf(AiKeyword.of("NVIDIA")), 2, now, now)
            .accept(listOf(AiKeyword.of("NVIDIA")), 3, now, now)
    }
}
