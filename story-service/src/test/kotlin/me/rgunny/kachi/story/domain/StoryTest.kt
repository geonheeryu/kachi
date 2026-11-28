package me.rgunny.kachi.story.domain

import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.article
import me.rgunny.kachi.story.fixture.StoryTestFixture.embedding
import me.rgunny.kachi.story.fixture.StoryTestFixture.restoredStory
import me.rgunny.kachi.story.fixture.StoryTestFixture.story
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("Story")
class StoryTest {
    private val otherStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000002"))
    private val thirdStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000003"))
    private val otherNewsId = NewsId.of(UUID.fromString("018f0000-0000-7000-8000-000000000010"))

    @Nested
    @DisplayName("open()")
    inner class Open {

        @Test
        @DisplayName("첫 기사의 소속·임베딩·키워드·발행 시각으로 연다")
        fun openWithFirstArticle() {
            val first = article(keywords = listOf("nvidia", "ai"), publishedAt = NOW.minus(Duration.ofHours(3)))

            val story = Story.open(first, NOW)

            assertEquals(first.storyId, story.id)
            assertEquals(StoryStatus.OPEN, story.status)
            assertEquals(first.embedding, story.centroid)
            assertEquals(1, story.articleCount)
            assertEquals(setOf(StoryKeyword.of("nvidia"), StoryKeyword.of("ai")), story.keywords)
            assertEquals(NOW, story.openedAt)
            assertEquals(first.publishedAt, story.lastArticleAt)
            assertNull(story.closedAt)
            assertNull(story.parentStoryId)
            assertNull(story.mergedInto)
            assertEquals(emptySet(), story.noMergeWith)
            assertFalse(story.autoSplitDisabled)
            assertEquals(0, story.version)
        }

        @Test
        @DisplayName("자기 자신을 부모로 둘 수 없다")
        fun rejectSelfParent() {
            assertFailsWith<IllegalArgumentException> { Story.open(article(), NOW, parentStoryId = STORY_ID) }
        }
    }

    @Nested
    @DisplayName("restore()")
    inner class Restore {

        @Test
        @DisplayName("CLOSED가 아닌데 closedAt이 있거나 mergedInto가 있으면 거부한다")
        fun rejectInconsistentState() {
            assertFailsWith<IllegalArgumentException> { restore(status = StoryStatus.OPEN, closedAt = NOW) }
            assertFailsWith<IllegalArgumentException> { restore(status = StoryStatus.CLOSED, closedAt = null) }
            assertFailsWith<IllegalArgumentException> { restore(status = StoryStatus.OPEN, mergedInto = otherStoryId) }
        }

        @Test
        @DisplayName("기사 수 0, 빈 키워드, 음수 version은 거부한다")
        fun rejectInvalidCounts() {
            assertFailsWith<IllegalArgumentException> { restore(articleCount = 0) }
            assertFailsWith<IllegalArgumentException> { restore(keywords = emptySet()) }
            assertFailsWith<IllegalArgumentException> { restore(version = -1) }
        }

        @Test
        @DisplayName("자기 자신을 병합 금지 상대로 둘 수 없다")
        fun rejectSelfInNoMergeWith() {
            assertFailsWith<IllegalArgumentException> { restore(noMergeWith = setOf(otherStoryId, STORY_ID)) }
        }

        @Test
        @DisplayName("병합 금지 상대와 자동 분리 거부 표시를 그대로 복원한다")
        fun restoreSplitFields() {
            val restored = restore(noMergeWith = setOf(otherStoryId), autoSplitDisabled = true)

            assertEquals(setOf(otherStoryId), restored.noMergeWith)
            assertTrue(restored.autoSplitDisabled)
        }

        private fun restore(
            status: StoryStatus = StoryStatus.OPEN,
            articleCount: Int = 1,
            keywords: Set<StoryKeyword> = setOf(StoryKeyword.of("nvidia")),
            closedAt: java.time.Instant? = null,
            mergedInto: StoryId? = null,
            noMergeWith: Set<StoryId> = emptySet(),
            autoSplitDisabled: Boolean = false,
            version: Long = 0
        ): Story {
            return Story.restore(
                id = STORY_ID,
                status = status,
                centroid = embedding(1f),
                articleCount = articleCount,
                keywords = keywords,
                openedAt = NOW,
                lastArticleAt = NOW,
                closedAt = closedAt,
                parentStoryId = null,
                mergedInto = mergedInto,
                noMergeWith = noMergeWith,
                autoSplitDisabled = autoSplitDisabled,
                version = version
            )
        }
    }

    @Nested
    @DisplayName("mergeBlockedWith()")
    inner class MergeBlockedWith {

        @Test
        @DisplayName("한쪽만 상대를 갖고 있어도 양쪽에서 막힌다")
        fun blockedWhenEitherSideHoldsTheOther() {
            val holder = restoredStory(noMergeWith = setOf(otherStoryId))
            val other = restoredStory(id = otherStoryId)

            assertTrue(holder.mergeBlockedWith(other, emptyMap()))
            assertTrue(other.mergeBlockedWith(holder, emptyMap()))
        }

        @Test
        @DisplayName("서로를 갖지 않으면 막히지 않는다")
        fun notBlockedWhenNeitherHoldsTheOther() {
            val story = restoredStory(noMergeWith = setOf(thirdStoryId))
            val other = restoredStory(id = otherStoryId)

            assertFalse(story.mergeBlockedWith(other, emptyMap()))
            assertFalse(other.mergeBlockedWith(story, emptyMap()))
        }

        @Test
        @DisplayName("parentStoryId는 병합을 막지 않는다")
        fun parentDoesNotBlock() {
            val parent = restoredStory()
            val child = restoredStory(id = otherStoryId, parentStoryId = STORY_ID)

            assertFalse(parent.mergeBlockedWith(child, emptyMap()))
            assertFalse(child.mergeBlockedWith(parent, emptyMap()))
        }

        @Test
        @DisplayName("금지 상대가 흡수됐으면 끝까지 따라간 story와 양쪽에서 막힌다")
        fun blockedWithSurvivorOfAbsorbedCounterpart() {
            val holder = restoredStory(noMergeWith = setOf(thirdStoryId))
            val survivor = restoredStory(id = otherStoryId)
            val survivorIds = mapOf(thirdStoryId to otherStoryId)

            assertTrue(holder.mergeBlockedWith(survivor, survivorIds))
            assertTrue(survivor.mergeBlockedWith(holder, survivorIds))
        }

        @Test
        @DisplayName("양쪽의 금지 상대가 각각 상대편에 흡수됐어도 막힌다")
        fun blockedWhenBothCounterpartsWereAbsorbedCrosswise() {
            val fourthStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000004"))
            val first = restoredStory(noMergeWith = setOf(thirdStoryId))
            val second = restoredStory(id = otherStoryId, noMergeWith = setOf(fourthStoryId))
            val survivorIds = mapOf(thirdStoryId to otherStoryId, fourthStoryId to STORY_ID)

            assertTrue(first.mergeBlockedWith(second, survivorIds))
            assertTrue(second.mergeBlockedWith(first, survivorIds))
            assertFalse(first.mergeBlockedWith(second, emptyMap()))
        }

        @Test
        @DisplayName("금지 상대가 자기 자신에 흡수됐으면 그 항목은 막지 않는다")
        fun counterpartAbsorbedIntoSelfDoesNotBlock() {
            val holder = restoredStory(noMergeWith = setOf(thirdStoryId))
            val other = restoredStory(id = otherStoryId)
            val survivorIds = mapOf(thirdStoryId to STORY_ID)

            assertFalse(holder.mergeBlockedWith(other, survivorIds))
            assertFalse(other.mergeBlockedWith(holder, survivorIds))
        }

        @Test
        @DisplayName("따라간 끝이 제3의 story면 막히지 않는다")
        fun notBlockedWhenSurvivorIsThirdStory() {
            val fourthStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000004"))
            val holder = restoredStory(noMergeWith = setOf(thirdStoryId))
            val other = restoredStory(id = otherStoryId)

            assertFalse(holder.mergeBlockedWith(other, mapOf(thirdStoryId to fourthStoryId)))
        }
    }

    @Nested
    @DisplayName("attach()")
    inner class Attach {

        @Test
        @DisplayName("평균·기사 수·키워드·마지막 발행 시각·version이 함께 움직인다")
        fun attachArticle() {
            val story = story(article(embedding = embedding(1f, 0f), publishedAt = NOW.minus(Duration.ofHours(2))))
            val later = article(
                newsId = otherNewsId,
                embedding = embedding(0f, 1f),
                keywords = listOf("ai"),
                publishedAt = NOW.minus(Duration.ofHours(1))
            )

            val attached = story.attach(later, NOW)

            assertEquals(embedding(0.5f, 0.5f), attached.centroid)
            assertEquals(2, attached.articleCount)
            assertEquals(setOf(StoryKeyword.of("nvidia"), StoryKeyword.of("ai")), attached.keywords)
            assertEquals(later.publishedAt, attached.lastArticleAt)
            assertEquals(1, attached.version)
        }

        @Test
        @DisplayName("병합 금지 상대와 자동 분리 거부 표시는 그대로다")
        fun keepSplitFields() {
            val story = restoredStory(noMergeWith = setOf(otherStoryId), autoSplitDisabled = true)

            val attached = story.attach(article(newsId = otherNewsId), NOW)

            assertEquals(setOf(otherStoryId), attached.noMergeWith)
            assertTrue(attached.autoSplitDisabled)
        }

        @Test
        @DisplayName("더 이른 기사가 붙어도 마지막 발행 시각은 뒤로 가지 않는다")
        fun keepLatestPublishedAt() {
            val story = story(article(publishedAt = NOW))
            val earlier = article(newsId = otherNewsId, publishedAt = NOW.minus(Duration.ofDays(1)))

            assertEquals(NOW, story.attach(earlier, NOW).lastArticleAt)
        }

        @Test
        @DisplayName("다른 story의 기사는 거부한다")
        fun rejectForeignArticle() {
            assertFailsWith<IllegalArgumentException> { story().attach(article(storyId = otherStoryId), NOW) }
        }

        @Test
        @DisplayName("닫힌 story에는 붙일 수 없다")
        fun rejectWhenClosed() {
            assertFailsWith<IllegalStateException> { story().close(NOW).attach(article(newsId = otherNewsId), NOW) }
        }
    }

    @Nested
    @DisplayName("acceptsMore()")
    inner class AcceptsMore {

        @Test
        @DisplayName("열려 있고 상한 아래일 때만 받는다")
        fun openAndBelowMax() {
            val story = story()

            assertTrue(story.acceptsMore(2))
            assertFalse(story.acceptsMore(1))
            assertFalse(story.close(NOW).acceptsMore(2))
        }
    }

    @Nested
    @DisplayName("close()")
    inner class Close {

        @Test
        @DisplayName("CLOSED로 바꾸고 시각과 version을 남긴다")
        fun closeStory() {
            val closed = story().close(NOW)

            assertEquals(StoryStatus.CLOSED, closed.status)
            assertEquals(NOW, closed.closedAt)
            assertEquals(1, closed.version)
        }

        @Test
        @DisplayName("병합 금지 상대와 자동 분리 거부 표시는 그대로다")
        fun keepSplitFields() {
            val closed = restoredStory(noMergeWith = setOf(otherStoryId), autoSplitDisabled = true).close(NOW)

            assertEquals(setOf(otherStoryId), closed.noMergeWith)
            assertTrue(closed.autoSplitDisabled)
        }

        @Test
        @DisplayName("두 번 닫을 수 없다")
        fun rejectDoubleClose() {
            assertFailsWith<IllegalStateException> { story().close(NOW).close(NOW) }
        }
    }

    @Nested
    @DisplayName("recompose()")
    inner class Recompose {

        @Test
        @DisplayName("centroid 평균·기사 수·키워드 합집합·마지막 발행 시각을 다시 계산한다")
        fun recomputeDerivedState() {
            val first = article(embedding = embedding(1f, 0f), publishedAt = NOW.minus(Duration.ofHours(2)))
            val second = article(
                newsId = otherNewsId,
                embedding = embedding(0f, 1f),
                keywords = listOf("ai"),
                publishedAt = NOW.minus(Duration.ofHours(1))
            )
            val story = story(first)

            val recomposed = story.recompose(listOf(first, second), NOW)

            assertEquals(embedding(0.5f, 0.5f), recomposed.centroid)
            assertEquals(2, recomposed.articleCount)
            assertEquals(setOf(StoryKeyword.of("nvidia"), StoryKeyword.of("ai")), recomposed.keywords)
            assertEquals(second.publishedAt, recomposed.lastArticleAt)
            assertEquals(story.version + 1, recomposed.version)
        }

        @Test
        @DisplayName("빈 목록과 다른 story의 기사는 거부한다")
        fun rejectInvalidArticles() {
            assertFailsWith<IllegalArgumentException> { story().recompose(emptyList(), NOW) }
            assertFailsWith<IllegalArgumentException> {
                story().recompose(listOf(article(newsId = otherNewsId, storyId = otherStoryId)), NOW)
            }
        }

        @Test
        @DisplayName("닫힌 story는 재구성할 수 없다")
        fun rejectWhenClosed() {
            assertFailsWith<IllegalStateException> { story().close(NOW).recompose(listOf(article()), NOW) }
        }

        @Test
        @DisplayName("병합 금지 상대와 자동 분리 거부 표시를 바꾸지 않는다")
        fun keepSplitFields() {
            val story = restoredStory(noMergeWith = setOf(thirdStoryId), autoSplitDisabled = true)

            val recomposed = story.recompose(listOf(article()), NOW)

            assertEquals(setOf(thirdStoryId), recomposed.noMergeWith)
            assertTrue(recomposed.autoSplitDisabled)
            assertEquals(emptySet(), story().recompose(listOf(article()), NOW).noMergeWith)
        }
    }

    @Nested
    @DisplayName("recomposeAfterAutoSplit()")
    inner class RecomposeAfterAutoSplit {
        private val kept = article(embedding = embedding(1f, 0f), publishedAt = NOW.minus(Duration.ofHours(2)))
        private val leaving = article(
            newsId = otherNewsId,
            embedding = embedding(0f, 1f),
            keywords = listOf("ai"),
            publishedAt = NOW.minus(Duration.ofHours(1))
        )
        private val origin = story(kept).attach(leaving, NOW)

        @Test
        @DisplayName("원 story와 새 story가 서로를 병합 금지 상대로 갖고 version은 한 번씩 오른다")
        fun bothSidesHoldEachOther() {
            val moved = leaving.reassign(otherStoryId)

            val originAfter = origin.recomposeAfterAutoSplit(listOf(kept), otherStoryId, NOW)
            val opened = Story.open(moved, NOW, parentStoryId = origin.id)
            val created = opened.recomposeAfterAutoSplit(listOf(moved), origin.id, NOW)

            assertEquals(setOf(otherStoryId), originAfter.noMergeWith)
            assertEquals(origin.version + 1, originAfter.version)
            assertEquals(setOf(origin.id), created.noMergeWith)
            assertEquals(opened.version + 1, created.version)
            assertEquals(origin.id, created.parentStoryId)
            assertTrue(originAfter.mergeBlockedWith(created, emptyMap()))
            assertTrue(created.mergeBlockedWith(originAfter, emptyMap()))
        }

        @Test
        @DisplayName("파생 상태는 recompose와 같게 다시 계산한다")
        fun recomputeDerivedState() {
            val originAfter = origin.recomposeAfterAutoSplit(listOf(kept), otherStoryId, NOW)

            assertEquals(embedding(1f, 0f), originAfter.centroid)
            assertEquals(1, originAfter.articleCount)
            assertEquals(setOf(StoryKeyword.of("nvidia")), originAfter.keywords)
            assertEquals(kept.publishedAt, originAfter.lastArticleAt)
            assertFalse(originAfter.autoSplitDisabled)
        }

        @Test
        @DisplayName("이미 가진 병합 금지 상대에 더한다")
        fun addToExisting() {
            val story = restoredStory(noMergeWith = setOf(thirdStoryId))

            val after = story.recomposeAfterAutoSplit(listOf(article()), otherStoryId, NOW)

            assertEquals(setOf(thirdStoryId, otherStoryId), after.noMergeWith)
            assertEquals(setOf(thirdStoryId), story.noMergeWith)
            assertFalse(story.autoSplitDisabled)
            assertEquals(0, story.version)
        }

        @Test
        @DisplayName("자기 자신, 빈 목록, 다른 story의 기사, 닫힌 story는 거부한다")
        fun rejectInvalid() {
            assertFailsWith<IllegalArgumentException> { origin.recomposeAfterAutoSplit(listOf(kept), origin.id, NOW) }
            assertFailsWith<IllegalArgumentException> { origin.recomposeAfterAutoSplit(emptyList(), otherStoryId, NOW) }
            assertFailsWith<IllegalArgumentException> {
                origin.recomposeAfterAutoSplit(listOf(leaving.reassign(otherStoryId)), otherStoryId, NOW)
            }
            assertFailsWith<IllegalStateException> {
                origin.close(NOW).recomposeAfterAutoSplit(listOf(kept), otherStoryId, NOW)
            }
        }
    }

    @Nested
    @DisplayName("mergeInto() · absorb() · absorbByOperator()")
    inner class Merge {
        private val target = story(article(embedding = embedding(1f, 0f), publishedAt = NOW.minus(Duration.ofHours(5))))
        private val other = story(
            article(
                newsId = otherNewsId,
                storyId = otherStoryId,
                embedding = embedding(0f, 1f),
                keywords = listOf("ai"),
                publishedAt = NOW.minus(Duration.ofHours(1))
            )
        ).attach(
            article(
                newsId = NewsId.of(UUID.randomUUID()),
                storyId = otherStoryId,
                embedding = embedding(0f, 1f),
                keywords = listOf("ai")
            ),
            NOW
        )

        @Test
        @DisplayName("흡수된 쪽은 닫히고 어디로 갔는지 남긴다")
        fun mergedSideIsClosed() {
            val merged = other.mergeInto(target, NOW)

            assertEquals(StoryStatus.CLOSED, merged.status)
            assertEquals(target.id, merged.mergedInto)
            assertEquals(NOW, merged.closedAt)
        }

        @Test
        @DisplayName("흡수한 쪽은 기사 수로 가중한 평균과 합집합 키워드를 갖는다")
        fun absorbingSideAggregates() {
            val absorbed = target.absorb(other, NOW)

            assertEquals(embedding(1f / 3, 2f / 3), absorbed.centroid)
            assertEquals(3, absorbed.articleCount)
            assertEquals(setOf(StoryKeyword.of("nvidia"), StoryKeyword.of("ai")), absorbed.keywords)
            assertEquals(other.lastArticleAt, absorbed.lastArticleAt)
            assertEquals(StoryStatus.OPEN, absorbed.status)
            assertEquals(target.version + 1, absorbed.version)
            assertEquals(emptySet(), absorbed.noMergeWith)
            assertFalse(absorbed.autoSplitDisabled)
        }

        @Test
        @DisplayName("흡수된 쪽은 병합 금지 상대와 자동 분리 거부 표시를 그대로 둔다")
        fun mergedSideKeepsSplitFields() {
            val source = restoredStory(id = otherStoryId, noMergeWith = setOf(thirdStoryId), autoSplitDisabled = true)

            val merged = source.mergeInto(target, NOW)

            assertEquals(setOf(thirdStoryId), merged.noMergeWith)
            assertTrue(merged.autoSplitDisabled)
        }

        @Test
        @DisplayName("병합 금지 상대는 두 story의 합집합에서 두 story의 id를 뺀 값이다")
        fun absorbUnionsNoMergeWithWithoutBothIds() {
            val fourthStoryId = StoryId.of(UUID.fromString("018f0000-0000-7000-8000-000000000004"))
            val survivor = restoredStory(noMergeWith = setOf(otherStoryId, thirdStoryId))
            val source = restoredStory(id = otherStoryId, noMergeWith = setOf(STORY_ID, fourthStoryId))

            assertEquals(setOf(thirdStoryId, fourthStoryId), survivor.absorb(source, NOW).noMergeWith)
            assertEquals(setOf(thirdStoryId, fourthStoryId), survivor.absorbByOperator(source, NOW).noMergeWith)
        }

        @Test
        @DisplayName("금지 상대를 흡수한 story는 그 상대의 금지 쌍을 물려받아 원 story와 막힌다")
        fun inheritedPairStaysBlocked() {
            val origin = restoredStory(noMergeWith = setOf(otherStoryId))
            val split = restoredStory(id = otherStoryId, noMergeWith = setOf(STORY_ID))
            val absorber = restoredStory(id = thirdStoryId)

            val absorbed = absorber.absorb(split, NOW)

            assertEquals(setOf(STORY_ID), absorbed.noMergeWith)
            assertTrue(origin.mergeBlockedWith(absorbed, emptyMap()))
            assertTrue(absorbed.mergeBlockedWith(origin, emptyMap()))
        }

        @Test
        @DisplayName("병합 job은 둘 중 하나의 자동 분리 거부 표시를 물려받는다")
        fun absorbInheritsAutoSplitDisabled() {
            val plain = restoredStory()
            val disabled = restoredStory(id = otherStoryId, autoSplitDisabled = true)
            val plainOther = restoredStory(id = otherStoryId)

            assertTrue(plain.absorb(disabled, NOW).autoSplitDisabled)
            assertTrue(disabled.absorb(restoredStory(id = thirdStoryId), NOW).autoSplitDisabled)
            assertFalse(plain.absorb(plainOther, NOW).autoSplitDisabled)
        }

        @Test
        @DisplayName("운영자 병합은 자동 분리 거부를 표시하고 파생 상태는 absorb와 같다")
        fun operatorMergeDisablesAutoSplit() {
            val byOperator = target.absorbByOperator(other, NOW)
            val byJob = target.absorb(other, NOW)

            assertTrue(byOperator.autoSplitDisabled)
            assertEquals(byJob.centroid, byOperator.centroid)
            assertEquals(byJob.articleCount, byOperator.articleCount)
            assertEquals(byJob.keywords, byOperator.keywords)
            assertEquals(byJob.lastArticleAt, byOperator.lastArticleAt)
            assertEquals(target.version + 1, byOperator.version)
            assertEquals(emptySet(), target.noMergeWith)
            assertFalse(target.autoSplitDisabled)
            assertEquals(0, target.version)
        }

        @Test
        @DisplayName("자기 자신이나 닫힌 story와는 합칠 수 없다")
        fun rejectSelfOrClosed() {
            assertFailsWith<IllegalArgumentException> { target.absorb(target, NOW) }
            assertFailsWith<IllegalArgumentException> { target.absorbByOperator(target, NOW) }
            assertFailsWith<IllegalArgumentException> { target.absorbByOperator(other.close(NOW), NOW) }
            assertFailsWith<IllegalStateException> { target.close(NOW).absorbByOperator(other, NOW) }
            assertFailsWith<IllegalArgumentException> { target.absorb(other.close(NOW), NOW) }
            assertFailsWith<IllegalArgumentException> { other.mergeInto(target.close(NOW), NOW) }
            assertFailsWith<IllegalStateException> { other.close(NOW).mergeInto(target, NOW) }
        }
    }
}
