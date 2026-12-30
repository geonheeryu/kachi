package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.outbound.persistence.PersistenceAdapterIntegrationTest
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantineMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantinePersistenceAdapter
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.application.port.outbound.story.model.SummaryDueCondition
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StoryTitleKey
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query

@DisplayName("AiStoryPersistenceAdapter 통합 테스트")
class AiStoryPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var storyAdapter: AiStoryPersistenceAdapter

    @Autowired
    private lateinit var articleAdapter: AiStoryArticlePersistenceAdapter

    @Autowired
    private lateinit var quarantineAdapter: StoryQuarantinePersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    private val now = AiTestFixture.NOW

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), AiStoryMongoDocument::class.java).block()
        mongoTemplate.remove(Query(), AiStoryArticleMongoDocument::class.java).block()
        mongoTemplate.remove(Query(), StoryQuarantineMongoDocument::class.java).block()
    }

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000050$index")

    @Nested
    @DisplayName("openStory()와 attach()")
    inner class Record {

        @Test
        @DisplayName("첫 기사와 story 상태를 함께 저장한다")
        fun openStoryWithFirstArticle() = runBlocking {
            val outcome = articleAdapter.openStory(AiTestFixture.aiStory(), AiTestFixture.storyArticle())

            assertEquals(RecordStoryArticleOutcome.RECORDED, outcome)
            assertEquals(1, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.pendingCount)
            assertEquals(1, articleAdapter.findPendingByStory(AiTestFixture.STORY_ID, 10).size)
        }

        @Test
        @DisplayName("같은 newsId는 DUPLICATED, 있는 story의 open은 STORY_CHANGED다")
        fun classifyDuplicates() = runBlocking {
            articleAdapter.openStory(AiTestFixture.aiStory(), AiTestFixture.storyArticle())

            val duplicated = articleAdapter.openStory(
                AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID),
                AiTestFixture.storyArticle()
            )
            val storyChanged = articleAdapter.openStory(
                AiTestFixture.aiStory(),
                AiTestFixture.storyArticle(newsId = newsId(9))
            )

            assertEquals(RecordStoryArticleOutcome.DUPLICATED, duplicated)
            assertEquals(RecordStoryArticleOutcome.STORY_CHANGED, storyChanged)
        }

        @Test
        @DisplayName("attach는 story CAS가 어긋나면 기사 저장까지 되돌린다")
        fun rollbackArticleOnCasMiss() = runBlocking {
            val story = AiTestFixture.aiStory()
            articleAdapter.openStory(story, AiTestFixture.storyArticle())
            val accepted = story.accept(listOf(AiKeyword.of("NVIDIA")), 2, now, now)

            val outcome = articleAdapter.attach(
                article = AiTestFixture.storyArticle(newsId = newsId(1)),
                story = accepted,
                expectedVersion = story.version + 7
            )

            assertEquals(RecordStoryArticleOutcome.STORY_CHANGED, outcome)
            assertEquals(1, articleAdapter.findPendingByStory(AiTestFixture.STORY_ID, 10).size)
            assertEquals(story.version, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.version)
        }

        @Test
        @DisplayName("attach가 성공하면 기사와 story 전이가 함께 저장된다")
        fun attachArticle() = runBlocking {
            val story = AiTestFixture.aiStory()
            articleAdapter.openStory(story, AiTestFixture.storyArticle(attachedAt = now))
            val accepted = story.accept(listOf(AiKeyword.of("GPU")), 2, now.plusSeconds(60), now.plusSeconds(60))

            val outcome = articleAdapter.attach(
                article = AiTestFixture.storyArticle(newsId = newsId(1), attachedAt = now.plusSeconds(60)),
                story = accepted,
                expectedVersion = story.version
            )

            assertEquals(RecordStoryArticleOutcome.RECORDED, outcome)
            val saved = storyAdapter.findByStoryId(AiTestFixture.STORY_ID)
            assertEquals(2, saved?.pendingCount)
            assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), saved?.keywords)
            val pending = articleAdapter.findPendingByStory(AiTestFixture.STORY_ID, 10)
            assertEquals(listOf(now, now.plusSeconds(60)), pending.map { it.attachedAt })
            assertEquals(listOf(now.minusSeconds(60), now), pending.map { it.collectedAt })
        }
    }

    @Nested
    @DisplayName("같은 제목의 기사와 existsTitle()")
    inner class RepeatedArticle {

        @Test
        @DisplayName("같은 제목의 기사는 저장하고 미요약 조회에서 뺀다")
        fun skipRepeatedInPending() = runBlocking {
            val story = AiTestFixture.aiStory()
            articleAdapter.openStory(story, AiTestFixture.storyArticle())

            val outcome = articleAdapter.attach(
                article = AiTestFixture.storyArticle(newsId = newsId(1)).markRepeated(),
                story = story.acceptRepeated(story.keywords, 2, now),
                expectedVersion = story.version
            )

            assertEquals(RecordStoryArticleOutcome.RECORDED, outcome)
            assertEquals(
                listOf(AiTestFixture.NEWS_ID),
                articleAdapter.findPendingByStory(AiTestFixture.STORY_ID, 10).map { it.newsId }
            )
            val stored = mongoTemplate.findById(newsId(1), AiStoryArticleMongoDocument::class.java).block()!!.toDomain()
            assertTrue(stored.repeated)
        }

        @Test
        @DisplayName("표기만 다른 제목은 같은 story 안에서만 찾는다")
        fun findSameTitleInStory() = runBlocking {
            articleAdapter.openStory(AiTestFixture.aiStory(), AiTestFixture.storyArticle(title = "\"NVIDIA\" 신제품 - 연합뉴스"))
            val sameTitle = StoryTitleKey.of("NAVER", "nvidia 신제품")

            assertTrue(articleAdapter.existsTitle(AiTestFixture.STORY_ID, sameTitle))
            assertFalse(articleAdapter.existsTitle(AiTestFixture.OTHER_STORY_ID, sameTitle))
            assertFalse(articleAdapter.existsTitle(AiTestFixture.STORY_ID, StoryTitleKey.of("NAVER", "nvidia 실적")))
        }
    }

    @Nested
    @DisplayName("update()와 findSummaryDue()")
    inner class DueQuery {

        @Test
        @DisplayName("version이 기대값일 때만 갱신한다")
        fun casUpdate() = runBlocking {
            val story = AiTestFixture.aiStory()
            storyAdapter.save(story)
            val summarized = story.summarized(1, null, now)

            assertTrue(storyAdapter.update(summarized, expectedVersion = story.version))
            assertFalse(storyAdapter.update(summarized, expectedVersion = story.version))
            assertEquals(1, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.latestVersion)
            assertEquals(story.keywords, storyAdapter.findByStoryId(story.storyId)?.summarizedKeywords)
        }

        @Test
        @DisplayName("버전이 없는 story는 첫 미요약 기사의 시각으로 찾는다")
        fun findFirstVersionDue() = runBlocking {
            saveStory(1, attachedMinutesAgo = 10)
            saveStory(2, attachedMinutesAgo = 9)

            assertEquals(listOf(storyId(1)), findDue())
        }

        @Test
        @DisplayName("버전이 있는 story는 마지막 버전의 시각으로 찾는다")
        fun findNextVersionDue() = runBlocking {
            saveSummarizedStory(1, versionMinutesAgo = 60, pending = 1)
            saveSummarizedStory(2, versionMinutesAgo = 59, pending = 1)

            assertEquals(listOf(storyId(1)), findDue())
        }

        @Test
        @DisplayName("미요약 기사가 충분히 쌓인 story는 더 이르게 찾는다")
        fun findFullStoryDue() = runBlocking {
            saveSummarizedStory(1, versionMinutesAgo = 30, pending = 3)
            saveSummarizedStory(2, versionMinutesAgo = 30, pending = 2)
            saveSummarizedStory(3, versionMinutesAgo = 29, pending = 3)

            assertEquals(listOf(storyId(1)), findDue())
        }

        @Test
        @DisplayName("미요약 기사가 없거나 흡수된 story는 찾지 않는다")
        fun skipStoryWithoutPending() = runBlocking {
            saveSummarizedStory(1, versionMinutesAgo = 120, pending = 0)
            storyAdapter.save(AiStory.trackMerged(storyId(2), storyId(1), minutesAgo(120)))

            assertEquals(emptyList(), findDue())
        }

        @Test
        @DisplayName("더 오래된 격리 story가 limit만큼 있어도 격리되지 않은 story를 돌려준다")
        fun excludeQuarantinedStories() = runBlocking {
            val quarantined = listOf(StoryId.of(newsId(1)), StoryId.of(newsId(2)))
            quarantined.forEach { storyId ->
                storyAdapter.save(AiTestFixture.aiStory(storyId = storyId, attachedAt = now.minus(Duration.ofHours(5))))
                quarantineAdapter.save(AiTestFixture.storyQuarantine(storyId = storyId, consecutiveFailures = 3))
            }
            // 임계치에 못 미친 story
            val trackingId = StoryId.of(newsId(3))
            storyAdapter.save(AiTestFixture.aiStory(storyId = trackingId, attachedAt = now.minus(Duration.ofHours(3))))
            quarantineAdapter.save(AiTestFixture.storyQuarantine(storyId = trackingId, consecutiveFailures = 1))
            // 격리가 해제된 story
            val releasedId = StoryId.of(newsId(4))
            storyAdapter.save(AiTestFixture.aiStory(storyId = releasedId, attachedAt = now.minus(Duration.ofHours(2))))
            quarantineAdapter.save(
                AiTestFixture.storyQuarantine(storyId = releasedId, consecutiveFailures = 3).release(now)
            )

            assertEquals(listOf(trackingId, releasedId), findDue(limit = quarantined.size))
        }

        private suspend fun findDue(limit: Int = 10): List<StoryId> {
            val condition = SummaryDueCondition(
                firstWaitedSince = minutesAgo(10),
                waitedSince = minutesAgo(60),
                fullSince = minutesAgo(30),
                minNewArticles = 3
            )

            return storyAdapter.findSummaryDue(condition, limit).map { it.storyId }
        }

        private suspend fun saveStory(index: Int, attachedMinutesAgo: Long) {
            storyAdapter.save(AiTestFixture.aiStory(storyId = storyId(index), attachedAt = minutesAgo(attachedMinutesAgo)))
        }

        /** 버전을 하나 만든 뒤 미요약 기사 [pending]건이 붙은 story를 저장하는 함수. */
        private suspend fun saveSummarizedStory(index: Int, versionMinutesAgo: Long, pending: Int) {
            val summarized = AiTestFixture.aiStory(storyId = storyId(index), attachedAt = minutesAgo(180))
                .summarized(1, null, minutesAgo(versionMinutesAgo))
            val story = (1..pending).fold(summarized) { story, count ->
                story.accept(listOf(AiKeyword.of("NVIDIA")), count + 1, now, now)
            }

            storyAdapter.save(story)
        }

        private fun storyId(index: Int): StoryId = StoryId.of(newsId(index))

        private fun minutesAgo(minutes: Long): Instant = now.minus(Duration.ofMinutes(minutes))
    }

    @Nested
    @DisplayName("findOldestPendingAt()")
    inner class OldestPending {

        @Test
        @DisplayName("미요약 기사를 기다리는 story에서 가장 이른 시각을 돌려준다")
        fun findOldest() = runBlocking {
            storyAdapter.save(AiTestFixture.aiStory(attachedAt = now.minus(Duration.ofMinutes(30))))
            storyAdapter.save(
                AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID, attachedAt = now.minus(Duration.ofMinutes(90)))
            )

            assertEquals(now.minus(Duration.ofMinutes(90)), storyAdapter.findOldestPendingAt(excluded = emptySet()))
        }

        @Test
        @DisplayName("제외한 story는 가장 오래 기다렸어도 보지 않는다")
        fun skipExcludedStory() = runBlocking {
            storyAdapter.save(AiTestFixture.aiStory(attachedAt = now.minus(Duration.ofMinutes(30))))
            storyAdapter.save(
                AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID, attachedAt = now.minus(Duration.ofMinutes(90)))
            )

            val oldest = storyAdapter.findOldestPendingAt(excluded = setOf(AiTestFixture.OTHER_STORY_ID))

            assertEquals(now.minus(Duration.ofMinutes(30)), oldest)
        }

        @Test
        @DisplayName("요약이 끝난 story와 흡수된 story만 있으면 null이다")
        fun returnNullWithoutPending() = runBlocking {
            storyAdapter.save(AiTestFixture.aiStory().summarized(1, null, now))
            storyAdapter.save(AiStory.trackMerged(AiTestFixture.OTHER_STORY_ID, AiTestFixture.STORY_ID, now))

            assertNull(storyAdapter.findOldestPendingAt(excluded = emptySet()))
        }

        @Test
        @DisplayName("oldestPendingAt index를 쓴다")
        fun useOldestPendingIndex() = runBlocking {
            storyAdapter.save(AiTestFixture.aiStory())

            val indexes = MongoIndexes(mongoTemplate)

            val chosen = indexes.chosenFor(
                AiStoryMongoDocument::class,
                oldestPendingQuery(excluded = setOf(AiTestFixture.OTHER_STORY_ID))
            )

            assertEquals(listOf("ix_stories_oldest_pending_at"), chosen)
        }
    }

    @Nested
    @DisplayName("merge()")
    inner class Merge {

        @Test
        @DisplayName("두 story의 전이와 미요약 기사 이동을 함께 쓴다")
        fun mergeMovesArticles() = runBlocking {
            val absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            val absorbing = AiTestFixture.aiStory()
            articleAdapter.openStory(absorbed, AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID))
            articleAdapter.openStory(absorbing, AiTestFixture.storyArticle(newsId = newsId(2)))

            val applied = storyAdapter.merge(
                absorbed = absorbed.mergeInto(absorbing.storyId, now),
                expectedAbsorbedVersion = absorbed.version,
                absorbing = absorbing.absorb(1, absorbed.oldestPendingAt, absorbed.keywords, now),
                expectedAbsorbingVersion = absorbing.version
            )

            assertTrue(applied)
            assertTrue(storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID)!!.merged)
            assertEquals(2, articleAdapter.findPendingByStory(AiTestFixture.STORY_ID, 10).size)
        }

        @Test
        @DisplayName("같은 제목의 기사는 흡수된 story에 남긴다")
        fun leaveRepeatedArticle() = runBlocking {
            val opened = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            articleAdapter.openStory(opened, AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID))
            val absorbed = opened.acceptRepeated(opened.keywords, 2, now)
            articleAdapter.attach(
                article = AiTestFixture.storyArticle(newsId = newsId(3), storyId = AiTestFixture.OTHER_STORY_ID).markRepeated(),
                story = absorbed,
                expectedVersion = opened.version
            )
            val absorbing = AiTestFixture.aiStory()
            articleAdapter.openStory(absorbing, AiTestFixture.storyArticle(newsId = newsId(2)))

            storyAdapter.merge(
                absorbed = absorbed.mergeInto(absorbing.storyId, now),
                expectedAbsorbedVersion = absorbed.version,
                absorbing = absorbing.absorb(1, absorbed.oldestPendingAt, absorbed.keywords, now),
                expectedAbsorbingVersion = absorbing.version
            )

            val repeated = mongoTemplate.findById(newsId(3), AiStoryArticleMongoDocument::class.java).block()!!
            assertEquals(AiTestFixture.OTHER_STORY_ID.value, repeated.storyId)
            assertEquals(2, articleAdapter.findPendingByStory(AiTestFixture.STORY_ID, 10).size)
        }

        @Test
        @DisplayName("한쪽 CAS라도 어긋나면 아무것도 바꾸지 않는다")
        fun rollbackOnAnyCasMiss() = runBlocking {
            val absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            val absorbing = AiTestFixture.aiStory()
            articleAdapter.openStory(absorbed, AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID))
            articleAdapter.openStory(absorbing, AiTestFixture.storyArticle(newsId = newsId(2)))

            val applied = storyAdapter.merge(
                absorbed = absorbed.mergeInto(absorbing.storyId, now),
                expectedAbsorbedVersion = absorbed.version,
                absorbing = absorbing.absorb(1, absorbed.oldestPendingAt, absorbed.keywords, now),
                expectedAbsorbingVersion = absorbing.version + 5
            )

            assertFalse(applied)
            assertNull(storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID)?.mergedInto)
            assertEquals(1, articleAdapter.findPendingByStory(AiTestFixture.OTHER_STORY_ID, 10).size)
        }
    }
}
