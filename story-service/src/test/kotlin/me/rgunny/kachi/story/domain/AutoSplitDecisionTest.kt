package me.rgunny.kachi.story.domain

import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.article
import me.rgunny.kachi.story.fixture.StoryTestFixture.embedding
import me.rgunny.kachi.story.fixture.StoryTestFixture.newsId
import me.rgunny.kachi.story.fixture.StoryTestFixture.restoredStory
import me.rgunny.kachi.story.fixture.StoryTestFixture.unitEmbedding
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("AutoSplitDecision")
class AutoSplitDecisionTest {
    private val otherStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000002"))
    private val thetaHigh = 0.70

    private val kept1 = article(newsId = newsId(1), embedding = embedding(1f, 0f))
    private val kept2 = article(newsId = newsId(2), embedding = embedding(1f, 0f))
    private val far1 = article(newsId = newsId(3), embedding = embedding(0f, 1f))
    private val far2 = article(newsId = newsId(4), embedding = embedding(0f, 1f))
    private val articles = listOf(kept1, kept2, far1, far2)
    private val story = restoredStory(articleCount = articles.size)
    private val unknown = newsId(99)

    @Nested
    @DisplayName("decide()")
    inner class Decide {

        @Test
        @DisplayName("흡수된 story의 요청은 전부 STORY_MERGED다")
        fun rejectMerged() {
            val merged = restoredStory(status = StoryStatus.CLOSED, closedAt = NOW, mergedInto = otherStoryId)
            val requested = setOf(far1.newsId, unknown)

            val decision = AutoSplitDecision.decide(merged, emptyList(), requested, thetaHigh)

            assertRejected(decision, mapOf(SplitRejectionReason.STORY_MERGED to requested))
        }

        @Test
        @DisplayName("닫힌 story의 요청은 전부 STORY_CLOSED다")
        fun rejectClosed() {
            val closed = restoredStory(status = StoryStatus.CLOSED, closedAt = NOW, articleCount = articles.size)
            val requested = setOf(far1.newsId, unknown)

            val decision = AutoSplitDecision.decide(closed, articles, requested, thetaHigh)

            assertRejected(decision, mapOf(SplitRejectionReason.STORY_CLOSED to requested))
        }

        @Test
        @DisplayName("story에 없는 기사뿐이면 전부 NOT_IN_STORY다")
        fun rejectNotInStory() {
            val requested = setOf(unknown, newsId(98))

            val decision = AutoSplitDecision.decide(story, articles, requested, thetaHigh)

            assertRejected(decision, mapOf(SplitRejectionReason.NOT_IN_STORY to requested))
        }

        @Test
        @DisplayName("자동 분리를 막아 둔 story는 AUTO_SPLIT_DISABLED다")
        fun rejectAutoSplitDisabled() {
            val disabled = restoredStory(articleCount = articles.size, autoSplitDisabled = true)
            val requested = setOf(far1.newsId, far2.newsId)

            val decision = AutoSplitDecision.decide(disabled, articles, requested, thetaHigh)

            assertRejected(decision, mapOf(SplitRejectionReason.AUTO_SPLIT_DISABLED to requested))
        }

        @Test
        @DisplayName("story의 기사 전부를 떼는 요청은 ALL_ARTICLES다")
        fun rejectAllArticles() {
            val requested = articles.map { it.newsId }.toSet()

            val decision = AutoSplitDecision.decide(story, articles, requested, thetaHigh)

            assertRejected(decision, mapOf(SplitRejectionReason.ALL_ARTICLES to requested))
        }

        @Test
        @DisplayName("기사 쌍 평균 코사인이 임계값 이상이면 TOO_SIMILAR다")
        fun rejectTooSimilar() {
            val requested = setOf(kept2.newsId)

            val decision = AutoSplitDecision.decide(story, listOf(kept1, kept2), requested, thetaHigh)

            assertRejected(decision, mapOf(SplitRejectionReason.TOO_SIMILAR to requested))
        }

        @Test
        @DisplayName("기사 쌍 평균 코사인이 임계값 미만이면 옮긴다")
        fun moveWhenFarEnough() {
            val requested = setOf(far1.newsId, far2.newsId)

            val decision = AutoSplitDecision.decide(story, articles, requested, thetaHigh)

            assertTrue(decision.accepted)
            assertEquals(requested, decision.movedNewsIds)
            assertEquals(emptyMap(), decision.rejectedNewsIds)
        }

        @Test
        @DisplayName("기사 하나씩이 아니라 요청 기사들과 남는 기사들의 기사 쌍 평균을 비교한다")
        fun compareMeanOfPairs() {
            val sameAsKept = article(newsId = newsId(5), embedding = embedding(1f, 0f))
            val opposite = article(newsId = newsId(6), embedding = unitEmbedding(-0.6f, 0.8f))
            val requested = setOf(sameAsKept.newsId, opposite.newsId)

            val decision = AutoSplitDecision.decide(story, listOf(kept1, sameAsKept, opposite), requested, thetaHigh)

            assertEquals(requested, decision.movedNewsIds)
        }

        @Test
        @DisplayName("centroid 코사인이 임계값 이상이어도 기사 쌍 평균 코사인이 임계값 미만이면 옮긴다")
        fun moveScatteredGroupsWithCloseCentroids() {
            val movingUp = article(newsId = newsId(11), embedding = unitEmbedding(0.6f, 0.8f, 0f))
            val movingDown = article(newsId = newsId(12), embedding = unitEmbedding(0.6f, -0.8f, 0f))
            val remainingFront = article(newsId = newsId(13), embedding = unitEmbedding(0.6f, 0f, 0.8f))
            val remainingBack = article(newsId = newsId(14), embedding = unitEmbedding(0.6f, 0f, -0.8f))
            val moving = Embedding.meanOf(listOf(movingUp.embedding, movingDown.embedding))
            val remaining = Embedding.meanOf(listOf(remainingFront.embedding, remainingBack.embedding))
            assertTrue(moving.cosine(remaining) >= thetaHigh)
            assertTrue(moving.meanPairCosine(remaining) < thetaHigh)
            val requested = setOf(movingUp.newsId, movingDown.newsId)

            val decision = AutoSplitDecision.decide(
                story,
                listOf(movingUp, remainingFront, movingDown, remainingBack),
                requested,
                thetaHigh
            )

            assertEquals(requested, decision.movedNewsIds)
            assertEquals(emptyMap(), decision.rejectedNewsIds)
        }

        @Test
        @DisplayName("일부만 story에 있으면 없는 것은 NOT_IN_STORY이고 있는 것은 따로 판정해 옮긴다")
        fun partialRequestMoved() {
            val decision = AutoSplitDecision.decide(story, articles, setOf(far1.newsId, unknown), thetaHigh)

            assertEquals(setOf(far1.newsId), decision.movedNewsIds)
            assertEquals(mapOf(SplitRejectionReason.NOT_IN_STORY to setOf(unknown)), decision.rejectedNewsIds)
        }

        @Test
        @DisplayName("일부만 story에 있으면 없는 것은 NOT_IN_STORY이고 있는 것은 따로 판정해 거절한다")
        fun partialRequestRejected() {
            val disabled = restoredStory(articleCount = articles.size, autoSplitDisabled = true)
            val inStory = setOf(kept2.newsId)

            assertRejected(
                AutoSplitDecision.decide(story, listOf(kept1, kept2), inStory + unknown, thetaHigh),
                mapOf(
                    SplitRejectionReason.NOT_IN_STORY to setOf(unknown),
                    SplitRejectionReason.TOO_SIMILAR to inStory
                )
            )
            assertRejected(
                AutoSplitDecision.decide(disabled, articles, inStory + unknown, thetaHigh),
                mapOf(
                    SplitRejectionReason.NOT_IN_STORY to setOf(unknown),
                    SplitRejectionReason.AUTO_SPLIT_DISABLED to inStory
                )
            )
            assertRejected(
                AutoSplitDecision.decide(story, listOf(kept1, kept2), setOf(kept1.newsId, kept2.newsId, unknown), thetaHigh),
                mapOf(
                    SplitRejectionReason.NOT_IN_STORY to setOf(unknown),
                    SplitRejectionReason.ALL_ARTICLES to setOf(kept1.newsId, kept2.newsId)
                )
            )
        }

        @Test
        @DisplayName("자동 분리 거부가 기사 전부·유사도 판정보다 먼저다")
        fun autoSplitDisabledComesFirst() {
            val disabled = restoredStory(articleCount = articles.size, autoSplitDisabled = true)
            val requested = articles.map { it.newsId }.toSet()

            val decision = AutoSplitDecision.decide(disabled, articles, requested, thetaHigh)

            assertRejected(decision, mapOf(SplitRejectionReason.AUTO_SPLIT_DISABLED to requested))
        }

        @Test
        @DisplayName("기사 쌍 평균 코사인이 정확히 임계값이면 거절하고 바로 아래면 옮긴다")
        fun boundary() {
            val diagonal = article(newsId = newsId(7), embedding = unitEmbedding(1f, 1f))
            val antiDiagonal = article(newsId = newsId(8), embedding = unitEmbedding(1f, -1f))
            val group = listOf(kept1, diagonal, antiDiagonal)
            val requested = setOf(diagonal.newsId, antiDiagonal.newsId)
            val similarity = Embedding.meanOf(listOf(diagonal.embedding, antiDiagonal.embedding))
                .meanPairCosine(Embedding.meanOf(listOf(kept1.embedding)))

            val atThreshold = AutoSplitDecision.decide(story, group, requested, thetaHigh = similarity)
            val justBelow = AutoSplitDecision.decide(story, group, requested, thetaHigh = Math.nextUp(similarity))

            assertRejected(atThreshold, mapOf(SplitRejectionReason.TOO_SIMILAR to requested))
            assertEquals(requested, justBelow.movedNewsIds)
        }

        @Test
        @DisplayName("요청된 newsId는 어느 분기에서도 결과에서 빠지지 않고 한 곳에만 든다")
        fun everyRequestedNewsIdIsAnswered() {
            val merged = restoredStory(status = StoryStatus.CLOSED, closedAt = NOW, mergedInto = otherStoryId)
            val closed = restoredStory(status = StoryStatus.CLOSED, closedAt = NOW)
            val disabled = restoredStory(autoSplitDisabled = true)
            val requests = listOf(
                setOf(far1.newsId),
                setOf(far1.newsId, far2.newsId, unknown),
                setOf(kept1.newsId, far1.newsId),
                setOf(unknown),
                articles.map { it.newsId }.toSet(),
                articles.map { it.newsId }.toSet() + unknown
            )

            for (subject in listOf(story, merged, closed, disabled)) {
                for (requested in requests) {
                    val decision = AutoSplitDecision.decide(subject, articles, requested, thetaHigh)
                    val answered = decision.movedNewsIds.toList() + decision.rejectedNewsIds.values.flatten()

                    assertEquals(requested, answered.toSet())
                    assertEquals(requested.size, answered.size)
                    assertTrue(decision.rejectedNewsIds.values.none { it.isEmpty() })
                }
            }
        }

        @Test
        @DisplayName("빈 요청과 다른 story의 기사가 섞인 목록은 거부한다")
        fun rejectInvalidInput() {
            assertFailsWith<IllegalArgumentException> {
                AutoSplitDecision.decide(story, articles, emptySet(), thetaHigh)
            }
            assertFailsWith<IllegalArgumentException> {
                AutoSplitDecision.decide(story, articles + far1.reassign(otherStoryId), setOf(far1.newsId), thetaHigh)
            }
        }

        private fun assertRejected(decision: AutoSplitDecision, expected: Map<SplitRejectionReason, Set<NewsId>>) {
            assertFalse(decision.accepted)
            assertEquals(emptySet(), decision.movedNewsIds)
            assertEquals(expected, decision.rejectedNewsIds)
        }
    }
}
