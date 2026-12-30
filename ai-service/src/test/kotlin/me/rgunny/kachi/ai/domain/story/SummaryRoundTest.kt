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

    @Test
    @DisplayName("입력 탓 실패는 묶음을 줄이고, 한 건이면 세 번째에 제외하며, 제외가 상한이면 격리한다")
    fun reactToInputFailure() {
        val policy = AiTestFixture.ROUND_POLICY
        val opened = round(stepSize = 3)
        val failedTwice = opened.shrink(2).countSingleFailure(11).countSingleFailure(11)
        val excludedThree = (11L..13L).fold(opened) { round, seq -> round.skipExcluded(seq) }
            .countSingleFailure(14)
            .countSingleFailure(14)

        assertEquals(InputFailureReaction.SHRINK, opened.reactionToInputFailure(13, 3, policy))
        assertEquals(InputFailureReaction.RETRY, opened.reactionToInputFailure(11, 1, policy))
        assertEquals(InputFailureReaction.RETRY, opened.countSingleFailure(11).reactionToInputFailure(11, 1, policy))
        assertEquals(InputFailureReaction.EXCLUDE, failedTwice.reactionToInputFailure(11, 1, policy))
        assertEquals(InputFailureReaction.QUARANTINE, excludedThree.reactionToInputFailure(14, 1, policy))
    }

    @Test
    @DisplayName("두 번 실패한 기사가 범위에서 빠지면 다음 기사의 실패는 처음부터 센다")
    fun countFailuresPerArticle() {
        val policy = AiTestFixture.ROUND_POLICY
        val failedTwice = round().countSingleFailure(11).countSingleFailure(11)

        val failedNext = failedTwice.countSingleFailure(12)

        assertEquals(InputFailureReaction.RETRY, failedTwice.reactionToInputFailure(12, 1, policy))
        assertEquals(1, failedNext.singleFailures)
        assertEquals(InputFailureReaction.RETRY, failedNext.reactionToInputFailure(12, 1, policy))
        assertFailsWith<IllegalArgumentException> { failedNext.countSingleFailure(17) }
    }

    @Test
    @DisplayName("줄인 상한은 실패한 묶음의 절반이고 묶음 하나가 성공하면 처음 값과 연속 실패 0으로 돌아간다")
    fun shrinkAndRecover() {
        val shrunk = round(stepSize = 6).shrink(articleCount = 5)
        val recovered = shrunk.shrink(2).countSingleFailure(11).apply(AiTestFixture.summaryStep(11))

        assertEquals(2, shrunk.stepSize)
        assertEquals(6, recovered.stepSize)
        assertEquals(0, recovered.singleFailures)
        assertFailsWith<IllegalArgumentException> { shrunk.shrink(1) }
        assertFailsWith<IllegalArgumentException> { shrunk.shrink(3) }
    }

    @Test
    @DisplayName("제외한 기사는 초안을 바꾸지 않고 지나가고 다음 기사는 한 건부터 부른다")
    fun skipExcludedArticle() {
        val applied = round().apply(AiTestFixture.summaryStep(throughSeq = 12, articleCount = 2))

        val skipped = applied.countSingleFailure(13).skipExcluded(13)

        assertEquals(13, skipped.cursorSeq)
        assertEquals(1, skipped.stepSize)
        assertEquals(0, skipped.singleFailures)
        assertEquals(1, skipped.excludedCount)
        assertEquals(applied.draft, skipped.draft)
        assertEquals(applied.coveredCount, skipped.coveredCount)
        assertFailsWith<IllegalArgumentException> { skipped.skipExcluded(13) }
        assertFailsWith<IllegalArgumentException> { skipped.skipExcluded(17) }
    }
}
