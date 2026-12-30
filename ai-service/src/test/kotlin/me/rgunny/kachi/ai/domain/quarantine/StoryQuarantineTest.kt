package me.rgunny.kachi.ai.domain.quarantine

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StoryQuarantine")
class StoryQuarantineTest {

    private val now = AiTestFixture.NOW

    @Test
    @DisplayName("입력 탓 실패의 격리는 원인 기사와 후보별 시도를 갖는다")
    fun openByInputFailure() {
        val quarantine = AiTestFixture.storyQuarantine()

        assertTrue(quarantine.isQuarantined)
        assertEquals(StoryQuarantineReason.REPEATED_INPUT_FAILURE, quarantine.reason)
        assertEquals(AiTestFixture.NEWS_ID, quarantine.articleNewsId)
        assertEquals(listOf(AiTestFixture.llmAttempt()), quarantine.attempts)
        assertNull(quarantine.closedAt)
    }

    @Test
    @DisplayName("기사 수가 어긋난 격리에는 원인 기사가 없다")
    fun openByInconsistentRound() {
        val quarantine = StoryQuarantine.ofInconsistentRound(AiTestFixture.STORY_ID, emptyList(), now)

        assertEquals(StoryQuarantineReason.ROUND_INCONSISTENT, quarantine.reason)
        assertNull(quarantine.articleNewsId)
        assertTrue(quarantine.attempts.isEmpty())
    }

    @Test
    @DisplayName("같은 story를 다시 격리하면 새 기록이다")
    fun newRecordPerQuarantine() {
        assertNotEquals(AiTestFixture.storyQuarantine().id, AiTestFixture.storyQuarantine().id)
    }

    @Test
    @DisplayName("해제하면 닫힌 시각이 남고 다시 해제할 수 없다")
    fun releaseOnce() {
        val quarantine = AiTestFixture.storyQuarantine()

        val released = quarantine.release(now.plusSeconds(60))

        assertTrue(quarantine.isQuarantined)
        assertEquals(StoryQuarantineStatus.RELEASED, released.status)
        assertEquals(now.plusSeconds(60), released.closedAt)
        assertFailsWith<IllegalStateException> { released.release(now) }
    }

    @Test
    @DisplayName("흡수된 story의 기록은 병합으로 닫히고 해제할 수 없다")
    fun closeByMerge() {
        val quarantine = AiTestFixture.storyQuarantine()

        val merged = quarantine.closeByMerge(now.plusSeconds(60))

        assertTrue(quarantine.isQuarantined)
        assertEquals(StoryQuarantineStatus.MERGED, merged.status)
        assertEquals(now.plusSeconds(60), merged.closedAt)
        assertFailsWith<IllegalStateException> { merged.release(now) }
    }
}
