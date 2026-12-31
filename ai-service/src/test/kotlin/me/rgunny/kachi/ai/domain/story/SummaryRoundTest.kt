package me.rgunny.kachi.ai.domain.story

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SummaryRound")
class SummaryRoundTest {

    private val now = AiTestFixture.NOW

    private fun round(stepSize: Int = 3): SummaryRound {
        return SummaryRound.open(afterSeq = 10, cutSeq = 16, stepSize = stepSize, now = now)
    }

    @Test
    @DisplayName("묶음마다 초안을 바꾸고 읽은 자리와 기사 수, 가장 이른 수집 시각을 쌓는다")
    fun accumulateSteps() {
        val applied = round()
            .apply(AiTestFixture.summaryStep(throughSeq = 13, articleCount = 3, earliestCollectedAt = now))
            .apply(
                AiTestFixture.summaryStep(
                    throughSeq = 16,
                    articleCount = 2,
                    afterSeq = 13,
                    kind = StoryDevelopmentKind.NO_CHANGE,
                    earliestCollectedAt = now.minusSeconds(60),
                    draft = AiTestFixture.summaryDraft("둘째 초안")
                )
            )

        assertEquals(16, applied.cursorSeq)
        assertEquals("둘째 초안", applied.draft?.content)
        assertEquals(5, applied.coveredCount)
        assertEquals(now.minusSeconds(60), applied.earliestCollectedAt)
        assertEquals(AiTestFixture.TOKEN_USAGE + AiTestFixture.TOKEN_USAGE, applied.tokenUsage)
        assertTrue(applied.developed)
        assertEquals(StoryDevelopmentKind.DEVELOPMENT, applied.kind)
    }

    @Test
    @DisplayName("NO_CHANGE 묶음만 반영하면 새 전개가 아니다")
    fun noChangeOnly() {
        val applied = round().apply(AiTestFixture.summaryStep(12, 2, StoryDevelopmentKind.NO_CHANGE))

        assertFalse(applied.developed)
        assertEquals(StoryDevelopmentKind.NO_CHANGE, applied.kind)
    }

    @Test
    @DisplayName("읽은 자리로 되돌아가거나 라운드의 끝을 넘는 묶음은 거부한다")
    fun rejectOutOfRange() {
        assertFailsWith<IllegalArgumentException> { round().apply(AiTestFixture.summaryStep(10, afterSeq = 10)) }
        assertFailsWith<IllegalArgumentException> { round().apply(AiTestFixture.summaryStep(17, afterSeq = 10)) }
    }

    @Test
    @DisplayName("상한이나 일련번호 범위보다 많은 기사를 담은 묶음은 거부한다")
    fun rejectTooManyArticles() {
        assertFailsWith<IllegalArgumentException> { round().apply(AiTestFixture.summaryStep(16, articleCount = 4, afterSeq = 10)) }
        assertFailsWith<IllegalArgumentException> { round().apply(AiTestFixture.summaryStep(12, articleCount = 3, afterSeq = 10)) }
    }

    @Test
    @DisplayName("지금 읽은 자리와 다른 자리에서 시작한 묶음은 거부한다")
    fun rejectStaleStep() {
        val stale = AiTestFixture.summaryStep(throughSeq = 16, articleCount = 2, afterSeq = 14)

        assertFailsWith<IllegalArgumentException> { round().apply(stale) }
    }

    @Test
    @DisplayName("더 읽을 기사가 없으면 초안과 기사 수를 그대로 두고 끝으로 간다")
    fun finishKeepsDraft() {
        val applied = round().apply(AiTestFixture.summaryStep(throughSeq = 13, articleCount = 3))

        val finished = applied.finish()

        assertFalse(applied.finished)
        assertTrue(finished.finished)
        assertEquals(applied.draft, finished.draft)
        assertEquals(applied.coveredCount, finished.coveredCount)
    }

    @Test
    @DisplayName("다른 사건으로 판정된 묶음은 초안에 반영할 수 없다")
    fun rejectNewStoryStep() {
        assertFailsWith<IllegalArgumentException> {
            AiTestFixture.summaryStep(12, kind = StoryDevelopmentKind.NEW_STORY)
        }
    }

    @Test
    @DisplayName("묶음의 기사 수 상한은 1 이상이다")
    fun rejectEmptyStepSize() {
        assertFailsWith<IllegalArgumentException> { round(stepSize = 0) }
    }
}
