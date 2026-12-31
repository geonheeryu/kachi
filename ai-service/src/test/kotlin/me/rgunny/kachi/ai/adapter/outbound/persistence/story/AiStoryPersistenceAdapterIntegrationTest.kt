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
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.adapter.outbound.persistence.outbox.AiOutboxMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantineMongoDocument
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryMerge
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.PendingArticles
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
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    private val now = AiTestFixture.NOW
    private val schedule = AiTestFixture.SCHEDULE

    @BeforeEach
    fun cleanUp() {
        mongoTemplate.remove(Query(), AiStoryMongoDocument::class.java).block()
        mongoTemplate.remove(Query(), AiStoryArticleMongoDocument::class.java).block()
        mongoTemplate.remove(Query(), StoryQuarantineMongoDocument::class.java).block()
        mongoTemplate.remove(Query(), AiOutboxMongoDocument::class.java).block()
    }

    private fun newsId(index: Int): UUID = UUID.fromString("018f0000-0000-7000-8000-00000000050$index")

    private suspend fun findActive(storyId: StoryId, afterSeq: Long = 0): List<AiStoryArticle> {
        return articleAdapter.findActive(storyId = storyId, afterSeq = afterSeq, throughSeq = Long.MAX_VALUE, limit = 10)
    }

    /**
     * 저장된 story에 기사 하나를 더 붙이고 바뀐 story를 돌려주는 함수.
     */
    private suspend fun attachNext(story: AiStory, newsId: UUID, attachedAt: Instant = now): AiStory {
        val accepted = story.accept(null, attachedAt, schedule, now)
        val outcome = articleAdapter.attach(
            article = AiTestFixture.storyArticle(
                newsId = newsId,
                storyId = story.storyId,
                seq = story.nextSeq,
                title = "기사 $newsId",
                attachedAt = attachedAt
            ),
            story = accepted,
            expectedVersion = story.version
        )
        assertEquals(RecordStoryArticleOutcome.RECORDED, outcome)

        return accepted
    }

    @Nested
    @DisplayName("openStory()와 attach()")
    inner class Record {

        @Test
        @DisplayName("첫 기사와 story 상태를 함께 저장한다")
        fun openStoryWithFirstArticle() = runBlocking {
            val outcome = articleAdapter.openStory(AiTestFixture.aiStory(), AiTestFixture.storyArticle())

            assertEquals(RecordStoryArticleOutcome.RECORDED, outcome)
            assertEquals(1, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.pendingCount)
            assertEquals(1, findActive(AiTestFixture.STORY_ID).size)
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
            val accepted = story.accept(null, now, schedule, now)

            val outcome = articleAdapter.attach(
                article = AiTestFixture.storyArticle(newsId = newsId(1), seq = 2),
                story = accepted,
                expectedVersion = story.version + 7
            )

            assertEquals(RecordStoryArticleOutcome.STORY_CHANGED, outcome)
            assertEquals(1, findActive(AiTestFixture.STORY_ID).size)
            assertEquals(story.version, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.version)
        }

        @Test
        @DisplayName("attach가 성공하면 기사와 story 전이가 함께 저장된다")
        fun attachArticle() = runBlocking {
            val story = AiTestFixture.aiStory()
            articleAdapter.openStory(story, AiTestFixture.storyArticle(attachedAt = now))
            val accepted = story.accept(
                snapshot = AiTestFixture.storySnapshot(2, listOf("NVIDIA", "GPU"), 2),
                attachedAt = now.plusSeconds(60),
                schedule = schedule,
                now = now.plusSeconds(60)
            )

            val outcome = articleAdapter.attach(
                article = AiTestFixture.storyArticle(newsId = newsId(1), seq = 2, attachedAt = now.plusSeconds(60)),
                story = accepted,
                expectedVersion = story.version
            )

            assertEquals(RecordStoryArticleOutcome.RECORDED, outcome)
            val saved = storyAdapter.findByStoryId(AiTestFixture.STORY_ID)
            assertEquals(2, saved?.pendingCount)
            assertEquals(listOf(AiKeyword.of("NVIDIA"), AiKeyword.of("GPU")), saved?.keywords)
            assertEquals(2, saved?.sourceVersion)
            assertEquals(2, saved?.lastSeq)
            assertEquals(accepted.summaryDueAt, saved?.summaryDueAt)
            val pending = findActive(AiTestFixture.STORY_ID)
            assertEquals(listOf(1L, 2L), pending.map { it.seq })
            assertEquals(listOf(now, now.plusSeconds(60)), pending.map { it.attachedAt })
            assertEquals(listOf(now.minusSeconds(60), now), pending.map { it.collectedAt })
        }
    }

    @Nested
    @DisplayName("findActive()와 measurePending()")
    inner class ReadBySeq {

        @Test
        @DisplayName("일련번호 범위 안의 기사를 순서대로 건수까지 읽는다")
        fun readRange() = runBlocking {
            val opened = AiTestFixture.aiStory()
            articleAdapter.openStory(opened, AiTestFixture.storyArticle())
            (1..4).fold(opened) { story, index -> attachNext(story, newsId(index)) }

            val batch = articleAdapter.findActive(AiTestFixture.STORY_ID, afterSeq = 1, throughSeq = 4, limit = 2)

            assertEquals(listOf(2L, 3L), batch.map { it.seq })
            assertEquals(listOf(2L, 3L, 4L), articleAdapter.findActive(AiTestFixture.STORY_ID, 1, 4, 10).map { it.seq })
        }

        @Test
        @DisplayName("워터마크 뒤의 기사만 세고 가장 이른 붙은 시각을 돌려준다")
        fun measureAfterWatermark() = runBlocking {
            val opened = AiTestFixture.aiStory()
            articleAdapter.openStory(opened, AiTestFixture.storyArticle())
            val second = attachNext(opened, newsId(1), attachedAt = now.plusSeconds(60))
            attachNext(second, newsId(2), attachedAt = now.plusSeconds(30))

            assertEquals(
                PendingArticles(count = 2, oldestAttachedAt = now.plusSeconds(30)),
                articleAdapter.measurePending(AiTestFixture.STORY_ID, afterSeq = 1)
            )
            assertEquals(PendingArticles.NONE, articleAdapter.measurePending(AiTestFixture.STORY_ID, afterSeq = 3))
        }

        @Test
        @DisplayName("한 story에 같은 일련번호의 기사는 하나만 저장된다")
        fun rejectDuplicateSeq() = runBlocking {
            val story = AiTestFixture.aiStory()
            articleAdapter.openStory(story, AiTestFixture.storyArticle())

            val outcome = articleAdapter.attach(
                article = AiTestFixture.storyArticle(newsId = newsId(1), seq = 1),
                story = story.accept(null, now, schedule, now),
                expectedVersion = story.version
            )

            assertEquals(RecordStoryArticleOutcome.STORY_CHANGED, outcome)
            assertEquals(1, findActive(AiTestFixture.STORY_ID).size)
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
                article = AiTestFixture.storyArticle(newsId = newsId(1), seq = 2).markRepeated(),
                story = story.acceptRepeated(story.keywords, null, now),
                expectedVersion = story.version
            )

            assertEquals(RecordStoryArticleOutcome.RECORDED, outcome)
            assertEquals(
                listOf(AiTestFixture.NEWS_ID),
                findActive(AiTestFixture.STORY_ID).map { it.newsId }
            )
            val stored = mongoTemplate.findById(newsId(1), AiStoryArticleMongoDocument::class.java).block()!!.toDomain()
            assertEquals(AiStoryArticleStatus.REPEATED, stored.status)
            assertEquals(2, stored.seq)
        }

        @Test
        @DisplayName("표기만 다른 제목은 같은 story 안에서만 찾는다")
        fun findSameTitleInStory() = runBlocking {
            articleAdapter.openStory(AiTestFixture.aiStory(), AiTestFixture.storyArticle(title = "\"NVIDIA\" 신제품"))
            val sameTitle = StoryTitleKey.of("nvidia 신제품")

            assertTrue(articleAdapter.existsTitle(AiTestFixture.STORY_ID, sameTitle))
            assertFalse(articleAdapter.existsTitle(AiTestFixture.OTHER_STORY_ID, sameTitle))
            assertFalse(articleAdapter.existsTitle(AiTestFixture.STORY_ID, StoryTitleKey.of("nvidia 실적")))
        }
    }

    @Nested
    @DisplayName("update()")
    inner class Update {

        @Test
        @DisplayName("진행 중인 라운드와 초안을 저장한 그대로 읽는다")
        fun roundTripRound() = runBlocking {
            val story = AiTestFixture.aiStory()
                .accept(null, now, schedule, now)
                .openRound(stepSize = 1, now = now)
                .applyStep(AiTestFixture.summaryStep(1), now)

            storyAdapter.save(story)

            assertEquals(story.round, storyAdapter.findByStoryId(story.storyId)?.round)
        }

        @Test
        @DisplayName("라운드의 실패 횟수와 제외한 기사, 재시작 횟수, 격리 시각을 저장한 그대로 읽는다")
        fun roundTripFailures() = runBlocking {
            val excluded = AiTestFixture.storyArticle().exclude(AiTestFixture.articleExclusion())
            val story = AiTestFixture.aiStory()
                .accept(null, now, schedule, now)
                .openRound(stepSize = 4, now = now)
                .restartRound(PendingArticles(count = 2, oldestAttachedAt = now), now)
                .excludeArticle(excluded, PendingArticles(count = 1, oldestAttachedAt = now), now)
                .countSingleFailure(seq = 2, now = now)
            storyAdapter.save(story)

            val found = storyAdapter.findByStoryId(story.storyId)

            assertEquals(story.round, found?.round)
            assertEquals(1, found?.roundRestarts)
            assertEquals(listOf(excluded.newsId), found?.unnotifiedExclusions)

            assertTrue(storyAdapter.update(AiTestFixture.quarantined(story, now), expectedVersion = story.version))
            assertEquals(now, storyAdapter.findByStoryId(story.storyId)?.quarantinedAt)
        }

        @Test
        @DisplayName("version이 기대값일 때만 갱신한다")
        fun casUpdate() = runBlocking {
            val story = AiTestFixture.aiStory()
            storyAdapter.save(story)
            val summarized = AiTestFixture.summarized(story)

            assertTrue(storyAdapter.update(summarized, expectedVersion = story.version))
            assertFalse(storyAdapter.update(summarized, expectedVersion = story.version))
            assertEquals(1, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.latestVersion)
            assertEquals(1, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.summarizedThroughSeq)
            assertEquals(story.keywords, storyAdapter.findByStoryId(story.storyId)?.summarizedKeywords)
        }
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

            assertEquals(now.minus(Duration.ofMinutes(90)), storyAdapter.findOldestPendingAt())
        }

        @Test
        @DisplayName("격리된 story는 가장 오래 기다렸어도 보지 않는다")
        fun skipQuarantinedStory() = runBlocking {
            storyAdapter.save(AiTestFixture.aiStory(attachedAt = now.minus(Duration.ofMinutes(30))))
            storyAdapter.save(
                AiTestFixture.quarantined(
                    AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID, attachedAt = now.minus(Duration.ofMinutes(90))),
                    now
                )
            )

            val oldest = storyAdapter.findOldestPendingAt()

            assertEquals(now.minus(Duration.ofMinutes(30)), oldest)
        }

        @Test
        @DisplayName("요약이 끝난 story와 흡수된 story만 있으면 null이다")
        fun returnNullWithoutPending() = runBlocking {
            storyAdapter.save(AiTestFixture.summarized(AiTestFixture.aiStory()))
            storyAdapter.save(AiStory.trackMerged(AiTestFixture.OTHER_STORY_ID, AiTestFixture.STORY_ID, now))

            assertNull(storyAdapter.findOldestPendingAt())
        }

        @Test
        @DisplayName("oldestPendingAt index를 쓴다")
        fun useOldestPendingIndex() = runBlocking {
            storyAdapter.save(AiTestFixture.aiStory())

            val indexes = MongoIndexes(mongoTemplate)

            val chosen = indexes.chosenFor(AiStoryMongoDocument::class, oldestPendingQuery())

            assertEquals(listOf("ix_stories_oldest_pending_at"), chosen)
        }
    }

    @Nested
    @DisplayName("merge()")
    inner class Merge {

        @Test
        @DisplayName("워터마크 위의 기사만 이어지는 일련번호로 옮기고 두 story의 전이를 함께 쓴다")
        fun mergeMovesArticles() = runBlocking {
            val opened = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            articleAdapter.openStory(opened, AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID))
            val summarized = AiTestFixture.summarized(opened)
            storyAdapter.update(summarized, expectedVersion = opened.version)
            val absorbed = attachNext(attachNext(summarized, newsId(2)), newsId(3))
            val absorbing = AiTestFixture.aiStory()
            articleAdapter.openStory(absorbing, AiTestFixture.storyArticle(newsId = newsId(4)))

            assertTrue(merge(absorbed, absorbing))

            assertTrue(storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID)!!.merged)
            assertEquals(3, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.lastSeq)
            assertEquals(
                listOf(newsId(4) to 1L, newsId(2) to 2L, newsId(3) to 3L),
                findActive(AiTestFixture.STORY_ID).map { it.newsId to it.seq }
            )
            assertEquals(listOf(newsId(1)), findActive(AiTestFixture.OTHER_STORY_ID).map { it.newsId })
        }

        @Test
        @DisplayName("같은 제목의 기사는 흡수된 story에 남긴다")
        fun leaveRepeatedArticle() = runBlocking {
            val opened = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            articleAdapter.openStory(opened, AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID))
            val absorbed = opened.acceptRepeated(opened.keywords, null, now)
            articleAdapter.attach(
                article = AiTestFixture.storyArticle(
                    newsId = newsId(3),
                    storyId = AiTestFixture.OTHER_STORY_ID,
                    seq = 2
                ).markRepeated(),
                story = absorbed,
                expectedVersion = opened.version
            )
            val absorbing = AiTestFixture.aiStory()
            articleAdapter.openStory(absorbing, AiTestFixture.storyArticle(newsId = newsId(2)))

            assertTrue(merge(absorbed, absorbing))

            val repeated = mongoTemplate.findById(newsId(3), AiStoryArticleMongoDocument::class.java).block()!!
            assertEquals(AiTestFixture.OTHER_STORY_ID.value, repeated.storyId)
            assertEquals(2, findActive(AiTestFixture.STORY_ID).size)
        }

        @Test
        @DisplayName("제외한 기사와 분리 응답을 기다리는 기사를 상태 그대로 옮기고 격리 기록과 이벤트를 함께 쓴다")
        fun mergeMovesHeldArticles() = runBlocking {
            val opened = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            articleAdapter.openStory(opened, AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID))
            val absorbed = attachNext(opened, newsId(2))
            val excluded = checkNotNull(findArticle(newsId(1))).exclude(AiTestFixture.articleExclusion())
            val waiting = checkNotNull(findArticle(newsId(2))).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now)
            saveArticles(excluded, waiting)
            val absorbing = AiTestFixture.aiStory()
            articleAdapter.openStory(absorbing, AiTestFixture.storyArticle(newsId = newsId(3)))
            val quarantine = AiTestFixture.storyQuarantine(storyId = AiTestFixture.OTHER_STORY_ID).closeByMerge(now)

            val merged = merge(
                absorbed = absorbed,
                absorbing = absorbing,
                splitPendings = listOf(StoryArticleChange(waiting, waiting.moveByMerge(AiTestFixture.STORY_ID, 4))),
                closedQuarantine = quarantine,
                exclusionNotice = AiTestFixture.outbox(eventKey = "excluded")
            )

            assertTrue(merged)
            assertEquals(4, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.lastSeq)
            assertEquals(2, findArticle(newsId(1))?.seq)
            assertEquals(excluded.exclusion, findArticle(newsId(1))?.exclusion)
            assertEquals(listOf(newsId(2) to 4L), articleAdapter.findSplitPending(AiTestFixture.STORY_ID).map { it.newsId to it.seq })
            assertEquals(waiting.split, findArticle(newsId(2))?.split)
            assertEquals(1, mongoTemplate.findAll(StoryQuarantineMongoDocument::class.java).collectList().block()!!.size)
            assertEquals(1, mongoTemplate.findAll(AiOutboxMongoDocument::class.java).collectList().block()!!.size)
        }

        @Test
        @DisplayName("한쪽 CAS라도 어긋나면 아무것도 바꾸지 않는다")
        fun rollbackOnAnyCasMiss() = runBlocking {
            val absorbed = AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID)
            val absorbing = AiTestFixture.aiStory()
            articleAdapter.openStory(absorbed, AiTestFixture.storyArticle(newsId = newsId(1), storyId = AiTestFixture.OTHER_STORY_ID))
            articleAdapter.openStory(absorbing, AiTestFixture.storyArticle(newsId = newsId(2)))

            assertFalse(merge(absorbed, absorbing, expectedAbsorbingVersion = absorbing.version + 5))

            assertNull(storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID)?.mergedInto)
            assertEquals(1, findActive(AiTestFixture.OTHER_STORY_ID).size)
        }

        private suspend fun merge(
            absorbed: AiStory,
            absorbing: AiStory,
            expectedAbsorbingVersion: Long = absorbing.version,
            splitPendings: List<StoryArticleChange> = emptyList(),
            closedQuarantine: StoryQuarantine? = null,
            exclusionNotice: AiOutbox? = null
        ): Boolean {
            return storyAdapter.merge(
                StoryMerge(
                    absorbed = StoryChange(absorbed.mergeInto(absorbing.storyId, now), absorbed.version),
                    absorbing = StoryChange(
                        absorbing.absorb(absorbed, splitPendings.size, null, schedule, now),
                        expectedAbsorbingVersion
                    ),
                    seqOffset = absorbing.seqOffsetOf(absorbed),
                    splitPendings = splitPendings,
                    closedQuarantine = closedQuarantine,
                    exclusionNotice = exclusionNotice
                )
            )
        }
    }

    @Nested
    @DisplayName("saveChanges()")
    inner class SaveChanges {

        private val source = AiTestFixture.aiStory()
        private val target = AiStory.open(AiTestFixture.OTHER_STORY_ID, AiTestFixture.storySnapshot(0, listOf("GPU")), now)
        private val article = AiTestFixture.storyArticle(newsId = newsId(1))
        private val moved = article.moveBySplit(AiTestFixture.OTHER_STORY_ID, seq = 1, splitAt = now)

        @Test
        @DisplayName("새 story를 열고 기사와 이벤트를 함께 쓴다")
        fun openStoryWithMovedArticle() = runBlocking {
            articleAdapter.openStory(source, article)

            assertTrue(storyAdapter.saveChanges(moves()))

            assertEquals(moved.split, findArticle(newsId(1))?.split)
            assertEquals(listOf(newsId(1)), findActive(AiTestFixture.OTHER_STORY_ID).map { it.newsId })
            assertEquals(0, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.pendingCount)
            assertEquals(1, storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID)?.pendingCount)
            assertEquals(1, mongoTemplate.findAll(AiOutboxMongoDocument::class.java).collectList().block()!!.size)
        }

        @Test
        @DisplayName("읽은 뒤에 기사의 상태가 바뀌었으면 아무것도 쓰지 않는다")
        fun writeNothingWhenArticleChanged() = runBlocking {
            articleAdapter.openStory(source, article)
            saveArticles(article.awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now))

            assertFalse(storyAdapter.saveChanges(moves()))

            assertEquals(source.version, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.version)
            assertNull(storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID))
            assertEquals(AiTestFixture.STORY_ID, findArticle(newsId(1))?.storyId)
        }

        @Test
        @DisplayName("새로 열 story가 그사이 생겼으면 아무것도 쓰지 않는다")
        fun writeNothingWhenStoryOpenedMeanwhile() = runBlocking {
            articleAdapter.openStory(source, article)
            storyAdapter.save(target)

            assertFalse(storyAdapter.saveChanges(moves()))

            assertEquals(source.version, storyAdapter.findByStoryId(AiTestFixture.STORY_ID)?.version)
            assertEquals(0, storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID)?.pendingCount)
        }

        private fun moves(): StoryArticleChanges {
            return StoryArticleChanges(
                stories = listOf(
                    StoryChange(source.moveOut(listOf(article), PendingArticles.NONE, null, schedule, now), source.version),
                    StoryChange(target.moveIn(listOf(moved), emptyList(), null, schedule, now), expectedVersion = null)
                ),
                articles = listOf(StoryArticleChange(before = article, after = moved)),
                outboxes = listOf(AiTestFixture.outbox())
            )
        }
    }

    private suspend fun findArticle(newsId: UUID): AiStoryArticle? = articleAdapter.findByNewsIds(listOf(newsId)).singleOrNull()

    private fun saveArticles(vararg articles: AiStoryArticle) {
        articles.forEach { mongoTemplate.save(AiStoryArticleMongoDocument.fromDomain(it)).block() }
    }
}
