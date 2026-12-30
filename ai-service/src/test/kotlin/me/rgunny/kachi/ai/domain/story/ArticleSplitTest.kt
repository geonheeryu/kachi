package me.rgunny.kachi.ai.domain.story

import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@DisplayName("ArticleSplit")
class ArticleSplitTest {

    private val now = AiTestFixture.NOW

    @ParameterizedTest
    @EnumSource(SplitRejectionReason::class, names = ["TOO_SIMILAR", "ALL_ARTICLES", "AUTO_SPLIT_DISABLED", "STORY_CLOSED"])
    @DisplayName("같은 답이 돌아올 사유로 거절되면 다시 요청할 수 없다")
    fun closeOnConclusiveRejection(reason: SplitRejectionReason) {
        val rejected = ArticleSplit.NONE.request("split:1", now).reject(reason)

        assertTrue(rejected.rejected)
        assertFalse(rejected.awaiting)
        assertFailsWith<IllegalArgumentException> { rejected.request("split:2", now) }
    }

    @ParameterizedTest
    @EnumSource(SplitRejectionReason::class, names = ["STORY_MERGED", "NOT_IN_STORY"])
    @DisplayName("소속이 어긋난 거절은 한 번 더 요청하고 두 번째에 끝낸다")
    fun retryOnceOnMismatch(reason: SplitRejectionReason) {
        val once = ArticleSplit.NONE.request("split:1", now).reject(reason)
        val twice = once.request("split:2", now).reject(reason)

        assertFalse(once.rejected)
        assertTrue(twice.rejected)
    }

    @Test
    @DisplayName("같은 분리와 그보다 앞선 분리는 이미 반영한 것으로 본다")
    fun supersedeEarlierSplit() {
        val splitAt = now.plusNanos(123_456)
        val moved = ArticleSplit.moved(splitAt)

        assertTrue(moved.supersedes(splitAt))
        assertTrue(moved.supersedes(now.minusSeconds(1)))
        assertFalse(moved.supersedes(now.plusSeconds(1)))
        assertFalse(ArticleSplit.NONE.supersedes(now))
    }
}
