package me.rgunny.kachi.ai.domain.story

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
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
    @DisplayName("요약 라운드")
    inner class Round {

        @Test
        @DisplayName("여는 시점까지의 기사만 범위로 삼고 그 뒤에 붙은 기사는 담지 않는다")
        fun fixRangeOnOpen() {
            val opened = AiTestFixture.aiStory().openRound(stepSize = 5, now = now)

            val accepted = opened.accept(null, now, schedule, now)

            assertEquals(opened.version + 1, accepted.version)
            assertEquals(1, accepted.round?.cutSeq)
            assertEquals(0, accepted.round?.cursorSeq)
            assertEquals(2, accepted.lastSeq)
        }

        @Test
        @DisplayName("예정 시각은 라운드를 연 시각이 된다")
        fun openRoundSetsDueAt() {
            val openedAt = now.plusSeconds(90)
            val story = AiTestFixture.aiStory()

            val opened = story.openRound(stepSize = 5, now = openedAt)

            assertEquals(openedAt, opened.summaryDueAt)
            assertNull(story.round)
        }

        @Test
        @DisplayName("열려 있는 동안 기사가 붙거나 병합이 들어와도 예정 시각은 연 시각이다")
        fun keepDueAtWhileOpen() {
            val openedAt = now.plus(Duration.ofMinutes(60))
            val opened = AiTestFixture.summarized(AiTestFixture.aiStory())
                .accept(null, now, schedule, now)
                .openRound(stepSize = 5, now = openedAt)

            val accepted = opened.accept(null, openedAt, schedule, openedAt).accept(null, openedAt, schedule, openedAt)
            val absorbed = opened.absorb(
                absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID),
                splitPendingCount = 0,
                snapshot = null,
                schedule = schedule,
                now = openedAt
            )

            assertEquals(3, accepted.pendingCount)
            assertEquals(openedAt, accepted.summaryDueAt)
            assertEquals(openedAt, absorbed.summaryDueAt)
        }

        @Test
        @DisplayName("범위를 모두 읽기 전에는 닫을 수 없다")
        fun rejectCloseBeforeCut() {
            val opened = AiTestFixture.aiStory().openRound(stepSize = 5, now = now)

            assertFailsWith<IllegalStateException> { opened.closeRound(PendingArticles.NONE, schedule, now) }
        }

        @Test
        @DisplayName("이미 열린 라운드가 있거나 미요약 기사가 없으면 열 수 없다")
        fun rejectOpen() {
            val opened = AiTestFixture.aiStory().openRound(stepSize = 5, now = now)

            assertFailsWith<IllegalStateException> { opened.openRound(stepSize = 5, now = now) }
            assertFailsWith<IllegalStateException> {
                AiTestFixture.summarized(AiTestFixture.aiStory()).openRound(stepSize = 5, now = now)
            }
        }

        @Test
        @DisplayName("견줄 요약이 없는 첫 묶음은 판정과 무관하게 새 전개다")
        fun firstStepIsDevelopment() {
            val opened = AiTestFixture.aiStory().openRound(stepSize = 5, now = now)

            StoryDevelopmentKind.entries.forEach { judged ->
                assertEquals(StoryDevelopmentKind.DEVELOPMENT, opened.stepKindOf(judged))
            }
            assertFailsWith<IllegalArgumentException> {
                opened.applyStep(AiTestFixture.summaryStep(1, kind = StoryDevelopmentKind.NO_CHANGE), now)
            }
        }

        @Test
        @DisplayName("초안이나 직전 버전이 있으면 판정을 그대로 쓴다")
        fun laterStepKeepsJudged() {
            val opened = AiTestFixture.aiStory()
                .accept(null, now, schedule, now)
                .openRound(stepSize = 1, now = now)
            val drafted = opened.applyStep(AiTestFixture.summaryStep(1), now)
            val versioned = AiTestFixture.summarized(AiTestFixture.aiStory())
                .accept(null, now, schedule, now)
                .openRound(stepSize = 1, now = now)

            StoryDevelopmentKind.entries.forEach { judged ->
                assertEquals(judged, drafted.stepKindOf(judged))
                assertEquals(judged, versioned.stepKindOf(judged))
            }
            assertNull(opened.round?.draft)
        }

        @Test
        @DisplayName("닫으면 라운드의 끝까지 요약된 새 버전이 되고 예정 시각이 비워진다")
        fun closeWithVersion() {
            val closed = AiTestFixture.summarized(AiTestFixture.aiStory(), now.plusSeconds(10))

            assertEquals(1, closed.latestVersion)
            assertEquals(now.plusSeconds(10), closed.latestVersionAt)
            assertEquals(closed.keywords, closed.summarizedKeywords)
            assertEquals(1, closed.summarizedThroughSeq)
            assertEquals(0, closed.pendingCount)
            assertNull(closed.oldestPendingAt)
            assertNull(closed.summaryDueAt)
            assertNull(closed.round)
        }

        @Test
        @DisplayName("요약하는 사이 붙은 기사가 남으면 새 버전 시각으로 예정 시각을 다시 계산한다")
        fun rescheduleRemaining() {
            val attachedAt = now.plusSeconds(30)

            val closed = AiTestFixture.aiStory()
                .openRound(stepSize = 5, now = now)
                .accept(null, attachedAt, schedule, attachedAt)
                .applyStep(AiTestFixture.summaryStep(1), now.plusSeconds(60))
                .closeRound(PendingArticles(count = 1, oldestAttachedAt = attachedAt), schedule, now.plusSeconds(60))

            assertEquals(1, closed.summarizedThroughSeq)
            assertEquals(1, closed.pendingCount)
            assertEquals(attachedAt, closed.oldestPendingAt)
            assertEquals(now.plusSeconds(60).plus(Duration.ofMinutes(60)), closed.summaryDueAt)
        }

        @Test
        @DisplayName("초안에 반영한 기사가 없으면 버전 없이 워터마크만 옮긴다")
        fun closeWithoutVersion() {
            val opened = AiTestFixture.aiStory().openRound(stepSize = 5, now = now)
            val finished = opened.finishRound(now.plusSeconds(60))

            val closed = finished.closeRound(PendingArticles.NONE, schedule, now.plusSeconds(60))

            assertEquals(0, opened.round?.cursorSeq)
            assertEquals(1, finished.round?.cursorSeq)
            assertEquals(0, finished.summarizedThroughSeq)
            assertEquals(0, closed.latestVersion)
            assertNull(closed.latestVersionAt)
            assertEquals(1, closed.summarizedThroughSeq)
            assertNull(closed.round)
        }

        @Test
        @DisplayName("열린 라운드가 없으면 묶음을 반영하거나 닫을 수 없다")
        fun rejectWithoutRound() {
            val story = AiTestFixture.aiStory()

            assertFailsWith<IllegalStateException> { story.applyStep(AiTestFixture.summaryStep(1), now) }
            assertFailsWith<IllegalStateException> { story.closeRound(PendingArticles.NONE, schedule, now) }
        }

        @Test
        @DisplayName("흡수된 story의 라운드는 버려지고 흡수한 story의 라운드는 이어진다")
        fun mergeKeepsAbsorbingRound() {
            val absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID).openRound(stepSize = 5, now = now)
            val absorbing = AiTestFixture.aiStory().openRound(stepSize = 5, now = now)

            assertNull(absorbed.mergeInto(absorbing.storyId, now).round)
            assertEquals(absorbing.round, absorbing.absorb(absorbed, 0, null, schedule, now).round)
        }
    }

    @Nested
    @DisplayName("요약 실패")
    inner class Failure {

        private val opened = AiTestFixture.aiStory()
            .accept(null, now, schedule, now)
            .openRound(stepSize = 4, now = now)
        private val excluded = AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion())
        private val remaining = PendingArticles(count = 1, oldestAttachedAt = now)

        @Test
        @DisplayName("묶음을 줄이거나 한 건의 실패를 세면 열린 라운드만 바뀐다")
        fun changeRoundOnly() {
            val shrunk = opened.shrinkStep(articleCount = 2, now = now)
            val failed = opened.countSingleFailure(seq = 1, now = now)

            assertEquals(1, shrunk.round?.stepSize)
            assertEquals(1, failed.round?.singleFailures)
            assertEquals(2, failed.pendingCount)
            assertEquals(4, opened.round?.stepSize)
            assertEquals(0, opened.round?.singleFailures)
        }

        @Test
        @DisplayName("제외한 기사는 미요약에서 빠지고 알릴 목록에 남는다")
        fun excludeArticle() {
            val story = opened.excludeArticle(excluded, remaining, now)

            assertEquals(2, opened.pendingCount)
            assertTrue(opened.unnotifiedExclusions.isEmpty())
            assertEquals(1, story.pendingCount)
            assertEquals(1, story.round?.cursorSeq)
            assertEquals(listOf(excluded.newsId), story.unnotifiedExclusions)
        }

        @Test
        @DisplayName("제외 기록이 없거나 다른 story의 기사는 제외로 반영할 수 없다")
        fun rejectOtherArticle() {
            val other = AiTestFixture.storyArticle(storyId = AiTestFixture.OTHER_STORY_ID)
                .exclude(AiTestFixture.articleExclusion())

            assertFailsWith<IllegalArgumentException> { opened.excludeArticle(AiTestFixture.storyArticle(), remaining, now) }
            assertFailsWith<IllegalArgumentException> { opened.excludeArticle(other, remaining, now) }
        }

        @Test
        @DisplayName("관리자가 라운드가 읽지 않은 기사를 빼면 라운드를 이어 가고, 읽은 기사를 빼면 초안을 버린다")
        fun excludeManually() {
            val drafted = opened.applyStep(AiTestFixture.summaryStep(1), now)

            val unread = drafted.excludeManually(AiTestFixture.storyArticle(seq = 2), remaining, schedule, now)
            val read = drafted.excludeManually(AiTestFixture.storyArticle(seq = 1), remaining, schedule, now)

            assertNotNull(drafted.round?.draft)
            assertEquals(2, drafted.pendingCount)
            assertEquals(drafted.round, unread.round)
            assertNull(read.round)
            assertEquals(listOf(1, 1), listOf(unread.pendingCount, read.pendingCount))
            assertTrue(unread.unnotifiedExclusions.isEmpty())
        }

        @Test
        @DisplayName("이미 요약한 기사는 관리자도 뺄 수 없다")
        fun rejectExcludingSummarized() {
            val summarized = AiTestFixture.summarized(AiTestFixture.aiStory())

            assertFalse(summarized.isPending(AiTestFixture.storyArticle()))
            assertFailsWith<IllegalArgumentException> {
                summarized.excludeManually(AiTestFixture.storyArticle(), PendingArticles.NONE, schedule, now)
            }
        }

        @Test
        @DisplayName("되돌린 기사는 다음 일련번호의 미요약이 되고 알릴 목록에서 빠지며 version은 한 번만 오른다")
        fun restoreArticle() {
            val story = opened.excludeArticle(excluded, remaining, now)

            val restored = story.restoreArticle(excluded.restoreTo(story.storyId, story.nextSeq), schedule, now)

            assertEquals(2, story.lastSeq)
            assertEquals(1, story.pendingCount)
            assertEquals(listOf(excluded.newsId), story.unnotifiedExclusions)
            assertEquals(3, restored.lastSeq)
            assertEquals(2, restored.pendingCount)
            assertTrue(restored.unnotifiedExclusions.isEmpty())
            assertEquals(story.version + 1, restored.version)
        }

        @Test
        @DisplayName("모든 기사를 제외한 라운드는 버전 없이 닫히고 알릴 목록이 비워진다")
        fun closeAfterExcludingAll() {
            val closed = AiTestFixture.aiStory()
                .openRound(stepSize = 4, now = now)
                .excludeArticle(excluded, PendingArticles.NONE, now)
                .closeRound(PendingArticles.NONE, schedule, now)

            assertEquals(0, closed.latestVersion)
            assertEquals(1, closed.summarizedThroughSeq)
            assertTrue(closed.unnotifiedExclusions.isEmpty())
        }

        @Test
        @DisplayName("다시 연 라운드는 초안 없이 처음 상한과 지금까지의 기사로 시작하고 version은 한 번만 오른다")
        fun restartRound() {
            val drafted = opened.accept(null, now, schedule, now)
                .applyStep(AiTestFixture.summaryStep(1), now)
                .excludeArticle(AiTestFixture.storyArticle(seq = 2).exclude(AiTestFixture.articleExclusion()), remaining, now)

            val restarted = drafted.restartRound(PendingArticles(count = 2, oldestAttachedAt = now), now.plusSeconds(5))

            assertEquals(SummaryRound.open(afterSeq = 0, cutSeq = 3, stepSize = 4, now = now.plusSeconds(5)), restarted.round)
            assertEquals(2, restarted.pendingCount)
            assertEquals(1, restarted.roundRestarts)
            assertEquals(drafted.unnotifiedExclusions, restarted.unnotifiedExclusions)
            assertEquals(drafted.version + 1, restarted.version)
            assertEquals(0, drafted.roundRestarts)
        }

        @Test
        @DisplayName("다시 열 때 남은 기사가 없으면 라운드와 예정 시각을 비운다")
        fun restartWithoutPending() {
            val restarted = opened.restartRound(PendingArticles.NONE, now)

            assertNull(restarted.round)
            assertNull(restarted.summaryDueAt)
            assertEquals(0, restarted.pendingCount)
        }

        @Test
        @DisplayName("제외한 기사만 있던 라운드를 다시 열면 알리지 않은 제외 기사를 비운다")
        fun clearExclusionsWithoutPending() {
            val excludedAll = opened.excludeArticle(excluded, PendingArticles.NONE, now)

            val restarted = excludedAll.restartRound(PendingArticles.NONE, now)

            assertEquals(listOf(excluded.newsId), excludedAll.unnotifiedExclusions)
            assertTrue(restarted.unnotifiedExclusions.isEmpty())
            assertEquals(excludedAll.version + 1, restarted.version)
        }

        @Test
        @DisplayName("연속 세 번째로 어긋난 라운드는 다시 열 수 없고 라운드를 닫으면 횟수가 0이 된다")
        fun limitRestarts() {
            val pending = PendingArticles(count = 2, oldestAttachedAt = now)
            val twice = opened.restartRound(pending, now).restartRound(pending, now)
            val closed = twice.finishRound(now).closeRound(PendingArticles.NONE, schedule, now)

            assertTrue(opened.canRestartRound(AiTestFixture.ROUND_POLICY))
            assertFalse(twice.canRestartRound(AiTestFixture.ROUND_POLICY))
            assertEquals(0, closed.roundRestarts)
        }

        @Test
        @DisplayName("격리하면 라운드와 예정 시각이 비고 기사가 붙어도 예정 시각이 생기지 않는다")
        fun quarantineStopsSummary() {
            val excludedOne = opened.excludeArticle(excluded, remaining, now)
            val quarantined = excludedOne.quarantine(remaining, now)
            val accepted = (1..3).fold(quarantined) { story, _ -> story.accept(null, now, schedule, now) }

            assertFalse(excludedOne.quarantined)
            assertNotNull(excludedOne.round)
            assertTrue(quarantined.quarantined)
            assertNull(quarantined.round)
            assertTrue(quarantined.unnotifiedExclusions.isEmpty())
            assertEquals(4, accepted.pendingCount)
            assertNull(accepted.summaryDueAt)
            assertFailsWith<IllegalStateException> { accepted.openRound(stepSize = 4, now = now) }
            assertFailsWith<IllegalStateException> { quarantined.quarantine(remaining, now) }
        }

        @Test
        @DisplayName("해제하면 쌓인 미요약 기사로 예정 시각을 다시 계산한다")
        fun releaseReschedules() {
            val quarantined = AiTestFixture.quarantined(opened.accept(null, now, schedule, now), now)

            val released = quarantined.release(schedule, now.plusSeconds(60))

            assertTrue(quarantined.quarantined)
            assertFalse(released.quarantined)
            assertEquals(now.plusSeconds(60), released.summaryDueAt)
            assertFailsWith<IllegalStateException> { released.release(schedule, now) }
        }
    }

    @Nested
    @DisplayName("moveOut()과 moveIn()")
    inner class Move {

        @Test
        @DisplayName("읽은 기사가 떠나면 라운드를 버리고 남은 기사로 예정 시각을 다시 계산한다")
        fun moveOutReadArticle() {
            val read = AiTestFixture.storyArticle(seq = 1)
            val opened = AiTestFixture.aiStory()
                .accept(null, now, schedule, now)
                .openRound(stepSize = 4, now = now)
                .applyStep(AiTestFixture.summaryStep(1), now)

            val left = opened.moveOut(listOf(read), PendingArticles(count = 1, oldestAttachedAt = now), null, schedule, now)

            assertNotNull(opened.round)
            assertEquals(2, opened.pendingCount)
            assertNull(left.round)
            assertEquals(1, left.pendingCount)
            assertNotNull(left.summaryDueAt)
        }

        @Test
        @DisplayName("분리 응답을 기다리던 기사가 떠나면 라운드를 이어 간다")
        fun keepRoundWhenWaitingArticleLeaves() {
            val waiting = AiTestFixture.storyArticle(seq = 1).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)
            val opened = AiTestFixture.aiStory()
                .accept(null, now, schedule, now)
                .openRound(stepSize = 4, now = now)
                .applyStep(AiTestFixture.summaryStep(1), now)

            val left = opened.moveOut(listOf(waiting), PendingArticles(count = 1, oldestAttachedAt = now), null, schedule, now)

            assertEquals(opened.round, left.round)
        }

        @Test
        @DisplayName("떠난 제외 기사는 알릴 목록에서 빠진다")
        fun moveOutUnnotifiedExclusion() {
            val excluded = AiTestFixture.storyArticle(seq = 1).exclude(AiTestFixture.articleExclusion())
            val story = AiTestFixture.aiStory()
                .openRound(stepSize = 4, now = now)
                .excludeArticle(excluded, PendingArticles.NONE, now)

            val left = story.moveOut(listOf(excluded), PendingArticles.NONE, null, schedule, now)

            assertEquals(listOf(excluded.newsId), story.unnotifiedExclusions)
            assertTrue(left.unnotifiedExclusions.isEmpty())
        }

        @Test
        @DisplayName("받은 기사는 이어지는 일련번호로 미요약에 더하고 알리지 않은 제외 기사는 알릴 목록에 더한다")
        fun moveInArticles() {
            val story = AiTestFixture.aiStory()
            val active = AiTestFixture.storyArticle(seq = 2, attachedAt = now.minusSeconds(60))
            val excluded = AiTestFixture.storyArticle(seq = 3)
                .exclude(AiTestFixture.articleExclusion())

            val received = story.moveIn(listOf(active, excluded), listOf(excluded.newsId), null, schedule, now)

            assertEquals(1, story.lastSeq)
            assertEquals(1, story.pendingCount)
            assertEquals(3, received.lastSeq)
            assertEquals(2, received.pendingCount)
            assertEquals(now.minusSeconds(60), received.oldestPendingAt)
            assertEquals(listOf(excluded.newsId), received.unnotifiedExclusions)
        }

        @Test
        @DisplayName("다른 story의 기사는 떠날 수 없고 일련번호가 이어지지 않는 기사는 받을 수 없다")
        fun rejectForeignOrGappedArticles() {
            val story = AiTestFixture.aiStory()
            val foreign = AiTestFixture.storyArticle(storyId = AiTestFixture.OTHER_STORY_ID, seq = 2)
            val gapped = AiTestFixture.storyArticle(seq = 5)

            assertFailsWith<IllegalArgumentException> {
                story.moveOut(listOf(foreign), PendingArticles.NONE, null, schedule, now)
            }
            assertFailsWith<IllegalArgumentException> { story.moveIn(listOf(foreign), emptyList(), null, schedule, now) }
            assertFailsWith<IllegalArgumentException> { story.moveIn(listOf(gapped), emptyList(), null, schedule, now) }
        }

        @Test
        @DisplayName("알릴 목록을 비워도 version은 그대로다")
        fun clearExclusions() {
            val excluded = AiTestFixture.storyArticle(seq = 1).exclude(AiTestFixture.articleExclusion())
            val story = AiTestFixture.aiStory()
                .openRound(stepSize = 4, now = now)
                .excludeArticle(excluded, PendingArticles.NONE, now)

            val cleared = story.clearExclusions()

            assertEquals(listOf(excluded.newsId), story.unnotifiedExclusions)
            assertTrue(cleared.unnotifiedExclusions.isEmpty())
            assertEquals(story.version, cleared.version)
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
            val absorbing = AiTestFixture.summarized(AiTestFixture.aiStory())
                .absorb(placeholder, 0, AiTestFixture.storySnapshot(2, listOf("NVIDIA", "GPU"), 2), schedule, now)

            assertTrue(absorbing.addsKeyword(listOf(gpu)))
            assertFalse(absorbing.addsKeyword(listOf(AiKeyword.of("NVIDIA"))))

            val pending = absorbing.accept(null, now, schedule, now)
            assertFalse(pending.addsKeyword(listOf(gpu)))
            assertFalse(AiTestFixture.summarized(pending).addsKeyword(listOf(gpu)))
        }
    }

    @Nested
    @DisplayName("mergeInto()와 absorb()")
    inner class Merge {

        @Test
        @DisplayName("흡수한 쪽이 워터마크 위 기사를 이어지는 일련번호로 받고 흡수된 쪽은 비워진다")
        fun mergeMovesPending() {
            val absorbed = AiTestFixture.summarized(AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID, attachedAt = now))
                .accept(null, now, schedule, now)
                .accept(null, now, schedule, now)
            val absorbing = AiTestFixture.aiStory(attachedAt = now.plusSeconds(60))

            val closed = absorbed.mergeInto(absorbing.storyId, now.plusSeconds(90))
            val merged = absorbing.absorb(
                absorbed = absorbed,
                splitPendingCount = 0,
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
            val absorbed = AiTestFixture.summarized(AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID))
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
