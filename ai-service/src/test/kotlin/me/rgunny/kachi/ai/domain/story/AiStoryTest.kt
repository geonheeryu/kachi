package me.rgunny.kachi.ai.domain.story

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("AiStory")
class AiStoryTest {

    private val now = AiTestFixture.NOW
    private val schedule = AiTestFixture.SCHEDULE

    @Nested
    @DisplayName("open()")
    inner class Open {

        @Test
        @DisplayName("기사 없이 스냅샷의 상태로 연다")
        fun openWithoutArticle() {
            val story = AiStory.open(AiTestFixture.STORY_ID, AiTestFixture.storySnapshot(sourceVersion = 4), now)

            assertEquals(4, story.sourceVersion)
            assertEquals(listOf(AiKeyword.of("NVIDIA")), story.keywords)
            assertEquals(0, story.pendingCount)
            assertEquals(0, story.lastSeq)
            assertEquals(1, story.nextSeq)
            assertEquals(1, story.nextVersion)
            assertNull(story.latestVersionAt)
            assertNull(story.summaryDueAt)
        }
    }

    @Nested
    @DisplayName("accept()")
    inner class Accept {

        @Test
        @DisplayName("기사마다 일련번호와 미요약 수가 1씩 오르고 첫 요약의 예정 시각이 생긴다")
        fun numberArticles() {
            val story = AiTestFixture.aiStory(attachedAt = now)

            val accepted = story.accept(null, now.plusSeconds(60), schedule, now.plusSeconds(60))

            assertEquals(1, story.lastSeq)
            assertEquals(2, accepted.lastSeq)
            assertEquals(2, accepted.pendingCount)
            assertEquals(now, accepted.oldestPendingAt)
            assertEquals(now.plus(Duration.ofMinutes(10)), accepted.summaryDueAt)
            assertEquals(story.version + 1, accepted.version)
        }

        @Test
        @DisplayName("정본의 첫 버전 0으로 연 story에 버전 1의 스냅샷이 반영된다")
        fun reflectAfterFirstVersion() {
            val story = AiStory.open(AiTestFixture.STORY_ID, AiTestFixture.storySnapshot(sourceVersion = 0), now)

            val accepted = story.accept(AiTestFixture.storySnapshot(1, listOf("NVIDIA", "GPU"), 2), now, schedule, now)

            assertEquals(1, accepted.sourceVersion)
            assertEquals(2, accepted.articleCount)
            assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), accepted.keywords)
        }

        @Test
        @DisplayName("더 높은 버전의 스냅샷만 키워드와 기사 수를 바꾼다")
        fun reflectOnlyNewerSnapshot() {
            val story = AiTestFixture.aiStory()
                .accept(AiTestFixture.storySnapshot(5, listOf("NVIDIA", "GPU"), 5), now, schedule, now)

            val late = story.accept(AiTestFixture.storySnapshot(3, listOf("NVIDIA"), 3), now, schedule, now)

            assertEquals(5, late.sourceVersion)
            assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), late.keywords)
            assertEquals(5, late.articleCount)
            assertEquals(3, late.pendingCount)
        }

        @Test
        @DisplayName("먼저 붙은 기사가 늦게 도착해도 기준 시각은 더 이른 값을 지킨다")
        fun keepEarliestPendingAt() {
            val accepted = AiTestFixture.aiStory(attachedAt = now)
                .accept(null, now.minusSeconds(120), schedule, now)

            assertEquals(now.minusSeconds(120), accepted.oldestPendingAt)
        }

        @Test
        @DisplayName("기사가 모이면 예정 시각이 앞당겨지고, 더 붙어도 늦춰지지 않는다")
        fun hastenOnly() {
            val gathered = AiTestFixture.aiStory()
                .accept(null, now, schedule, now.plusSeconds(1))
                .accept(null, now, schedule, now.plusSeconds(2))

            val more = gathered.accept(null, now, schedule, now.plusSeconds(90))

            assertEquals(now.plusSeconds(2), gathered.summaryDueAt)
            assertEquals(now.plusSeconds(2), more.summaryDueAt)
        }

        @Test
        @DisplayName("흡수된 story는 기사를 받을 수 없다")
        fun rejectMergedStory() {
            val merged = AiTestFixture.aiStory().mergeInto(AiTestFixture.OTHER_STORY_ID, now)

            assertFailsWith<IllegalStateException> { merged.accept(null, now, schedule, now) }
        }
    }

    @Nested
    @DisplayName("acceptRepeated()")
    inner class AcceptRepeated {

        @Test
        @DisplayName("같은 제목의 기사는 일련번호만 쓰고 미요약 수와 예정 시각을 그대로 둔다")
        fun keepPending() {
            val story = AiTestFixture.aiStory(attachedAt = now)

            val accepted = story.acceptRepeated(
                keywords = story.keywords,
                snapshot = AiTestFixture.storySnapshot(2, articleCount = 2),
                now = now.plusSeconds(10)
            )

            assertEquals(1, story.lastSeq)
            assertEquals(2, accepted.lastSeq)
            assertEquals(2, accepted.articleCount)
            assertEquals(1, accepted.pendingCount)
            assertEquals(now, accepted.oldestPendingAt)
            assertEquals(story.summaryDueAt, accepted.summaryDueAt)
            assertEquals(now.plusSeconds(10), accepted.updatedAt)
            assertEquals(story.version + 1, accepted.version)
        }

        @Test
        @DisplayName("흡수된 story는 거부한다")
        fun rejectMerged() {
            val merged = AiTestFixture.aiStory().mergeInto(AiTestFixture.OTHER_STORY_ID, now)

            assertFailsWith<IllegalStateException> { merged.acceptRepeated(merged.keywords, null, now) }
        }

        @Test
        @DisplayName("새 키워드가 붙은 기사는 거부한다")
        fun rejectNewKeyword() {
            val story = AiTestFixture.aiStory()

            assertFailsWith<IllegalArgumentException> { story.acceptRepeated(listOf(AiKeyword.of("GPU")), null, now) }
        }
    }

    @Nested
    @DisplayName("summarized()")
    inner class Summarized {

        @Test
        @DisplayName("끝까지 요약하면 워터마크가 마지막 일련번호가 되고 예정 시각이 비워진다")
        fun summarizeAll() {
            val story = AiTestFixture.aiStory()

            val summarized = story.summarized(
                throughSeq = 1,
                remaining = PendingArticles.NONE,
                schedule = schedule,
                now = now.plusSeconds(10)
            )

            assertEquals(0, story.latestVersion)
            assertEquals(1, story.pendingCount)
            assertEquals(1, summarized.latestVersion)
            assertEquals(now.plusSeconds(10), summarized.latestVersionAt)
            assertEquals(1, summarized.summarizedThroughSeq)
            assertEquals(0, summarized.pendingCount)
            assertNull(summarized.oldestPendingAt)
            assertNull(summarized.summaryDueAt)
        }

        @Test
        @DisplayName("요약하는 사이 붙은 기사가 남으면 새 버전 시각으로 예정 시각을 다시 계산한다")
        fun rescheduleRemaining() {
            val story = AiTestFixture.aiStory()
                .accept(null, now.plusSeconds(30), schedule, now.plusSeconds(30))

            val summarized = story.summarized(
                throughSeq = 1,
                remaining = PendingArticles(count = 1, oldestAttachedAt = now.plusSeconds(30)),
                schedule = schedule,
                now = now.plusSeconds(60)
            )

            assertEquals(1, summarized.pendingCount)
            assertEquals(now.plusSeconds(30), summarized.oldestPendingAt)
            assertEquals(now.plusSeconds(60).plus(Duration.ofMinutes(60)), summarized.summaryDueAt)
        }

        @Test
        @DisplayName("워터마크를 되돌리거나 마지막 일련번호를 넘는 요약은 거부한다")
        fun rejectOutOfRange() {
            val summarized = AiTestFixture.aiStory().summarized(1, PendingArticles.NONE, schedule, now)

            assertFailsWith<IllegalArgumentException> { summarized.summarized(1, PendingArticles.NONE, schedule, now) }
            assertFailsWith<IllegalArgumentException> { summarized.summarized(2, PendingArticles.NONE, schedule, now) }
        }
    }

    @Nested
    @DisplayName("addsKeyword()")
    inner class AddsKeyword {

        @Test
        @DisplayName("병합으로 들어온 키워드는 버전에 실리기 전까지 새 키워드다")
        fun treatMergedKeywordAsNewUntilSummarized() {
            val gpu = AiKeyword.of("GPU")
            val placeholder = AiStory.trackMerged(AiTestFixture.OTHER_STORY_ID, AiTestFixture.STORY_ID, now)
            val absorbing = AiTestFixture.aiStory()
                .summarized(1, PendingArticles.NONE, schedule, now)
                .absorb(placeholder, AiTestFixture.storySnapshot(2, listOf("NVIDIA", "GPU"), 2), schedule, now)

            assertTrue(absorbing.addsKeyword(listOf(gpu)))
            assertFalse(absorbing.addsKeyword(listOf(AiKeyword.of("NVIDIA"))))

            val pending = absorbing.accept(null, now, schedule, now)
            assertFalse(pending.addsKeyword(listOf(gpu)))
            assertFalse(pending.summarized(2, PendingArticles.NONE, schedule, now).addsKeyword(listOf(gpu)))
        }
    }

    @Nested
    @DisplayName("mergeInto()와 absorb()")
    inner class Merge {

        @Test
        @DisplayName("흡수한 쪽이 워터마크 위 기사를 이어지는 일련번호로 받고 흡수된 쪽은 비워진다")
        fun mergeMovesPending() {
            val absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID, attachedAt = now)
                .summarized(1, PendingArticles.NONE, schedule, now)
                .accept(null, now, schedule, now)
                .accept(null, now, schedule, now)
            val absorbing = AiTestFixture.aiStory(attachedAt = now.plusSeconds(60))

            val closed = absorbed.mergeInto(absorbing.storyId, now.plusSeconds(90))
            val merged = absorbing.absorb(
                absorbed = absorbed,
                snapshot = AiTestFixture.storySnapshot(2, listOf("NVIDIA", "tesla"), 4),
                schedule = schedule,
                now = now.plusSeconds(90)
            )

            assertFalse(absorbed.merged)
            assertEquals(2, absorbed.pendingCount)
            assertTrue(closed.merged)
            assertEquals(0, closed.pendingCount)
            assertNull(closed.oldestPendingAt)
            assertNull(closed.summaryDueAt)
            assertEquals(1, absorbing.lastSeq)
            assertEquals(3, merged.lastSeq)
            assertEquals(3, merged.pendingCount)
            assertEquals(now, merged.oldestPendingAt)
            assertEquals(now.plusSeconds(90), merged.summaryDueAt)
            assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("tesla")), merged.keywords)
            assertEquals(4, merged.articleCount)
        }

        @Test
        @DisplayName("옮기는 기사의 일련번호는 흡수한 story의 마지막 번호 바로 뒤부터 이어진다")
        fun offsetFollowsLastSeq() {
            val absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
                .summarized(1, PendingArticles.NONE, schedule, now)
                .accept(null, now, schedule, now)
            val absorbing = AiTestFixture.aiStory().accept(null, now, schedule, now)

            val movedSeq = absorbed.lastSeq + absorbing.seqOffsetOf(absorbed)

            assertEquals(absorbing.lastSeq + 1, movedSeq)
        }

        @Test
        @DisplayName("자기 자신에게는 흡수될 수 없다")
        fun rejectSelfMerge() {
            val story = AiTestFixture.aiStory()

            assertFailsWith<IllegalArgumentException> { story.mergeInto(story.storyId, now) }
        }

        @Test
        @DisplayName("자리표시는 흡수 사실만 갖고 미요약이 없다")
        fun trackMergedPlaceholder() {
            val placeholder = AiStory.trackMerged(
                storyId = AiTestFixture.OTHER_STORY_ID,
                mergedInto = AiTestFixture.STORY_ID,
                now = now
            )

            assertTrue(placeholder.merged)
            assertEquals(0, placeholder.pendingCount)
            assertEquals(AiTestFixture.STORY_ID, placeholder.mergedInto)
        }
    }
}
