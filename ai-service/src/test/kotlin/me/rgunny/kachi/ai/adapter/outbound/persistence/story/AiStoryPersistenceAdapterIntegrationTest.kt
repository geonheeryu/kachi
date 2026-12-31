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
import me.rgunny.kachi.ai.adapter.outbound.persistence.outbox.AiOutboxMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantineMongoDocument
import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor
import me.rgunny.kachi.ai.application.port.outbound.story.model.QuarantinedStories
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryMerge
import me.rgunny.kachi.ai.application.port.outbound.story.model.WaitingArticles
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StoryTitleKey
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.HeldStoryLock
import me.rgunny.kachi.ai.support.MongoIndexes
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.transaction.reactive.TransactionalOperator

@DisplayName("AiStoryPersistenceAdapter 통합 테스트")
class AiStoryPersistenceAdapterIntegrationTest : PersistenceAdapterIntegrationTest() {

    @Autowired
    private lateinit var storyAdapter: AiStoryPersistenceAdapter

    @Autowired
    private lateinit var articleAdapter: AiStoryArticlePersistenceAdapter

    @Autowired
    private lateinit var mongoTemplate: ReactiveMongoTemplate

    @Autowired
    private lateinit var transactionalOperator: TransactionalOperator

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
        @DisplayName("같은 newsId는 놓인 story에 따라 DUPLICATED와 IN_OTHER_STORY, 있는 story의 open은 STORY_CHANGED다")
        fun classifyDuplicates() = runBlocking {
            articleAdapter.openStory(AiTestFixture.aiStory(), AiTestFixture.storyArticle())

            val duplicated = articleAdapter.openStory(
                AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID),
                AiTestFixture.storyArticle()
            )
            val inOtherStory = articleAdapter.openStory(
                AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID),
                AiTestFixture.storyArticle(storyId = AiTestFixture.OTHER_STORY_ID)
            )
            val storyChanged = articleAdapter.openStory(
                AiTestFixture.aiStory(),
                AiTestFixture.storyArticle(newsId = newsId(9))
            )

            assertEquals(RecordStoryArticleOutcome.DUPLICATED, duplicated)
            assertEquals(RecordStoryArticleOutcome.IN_OTHER_STORY, inOtherStory)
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
        @DisplayName("같은 story를 바꾸는 트랜잭션이 끝나지 않았으면 attach는 STORY_CHANGED다")
        fun reportWriteConflictAsStoryChanged() = runBlocking {
            val story = AiTestFixture.aiStory()
            articleAdapter.openStory(story, AiTestFixture.storyArticle())

            val outcome = HeldStoryLock(mongoTemplate, transactionalOperator).during(story) {
                articleAdapter.attach(
                    article = AiTestFixture.storyArticle(newsId = newsId(1), seq = 2),
                    story = story.accept(null, now, schedule, now),
                    expectedVersion = story.version
                )
            }

            assertEquals(RecordStoryArticleOutcome.STORY_CHANGED, outcome)
            assertEquals(1, findActive(AiTestFixture.STORY_ID).size)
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
        @DisplayName("맡은 표시와 재시도할 시각, 미룬 횟수를 저장한 그대로 읽는다")
        fun roundTripClaim() = runBlocking {
            val claim = AiTestFixture.summaryClaim()
            val retry = AiTestFixture.WORKER_POLICY.retry
            val due = AiTestFixture.aiStory().accept(null, now, schedule, now).accept(null, now, schedule, now)
            val postponed = due.claimBy(claim, now).postpone(retry, now)
            storyAdapter.save(postponed)

            val found = storyAdapter.findByStoryId(postponed.storyId)
            assertEquals(postponed.retryAfter, found?.retryAfter)
            assertEquals(1, found?.retryAttempts)
            assertNull(found?.claim)

            val claimed = postponed.claimBy(claim, now.plus(retry.baseDelay))
            assertTrue(storyAdapter.update(claimed, expectedVersion = postponed.version))
            assertEquals(claim, storyAdapter.findByStoryId(postponed.storyId)?.claim)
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
    @DisplayName("findDue()와 countActive()")
    inner class Due {

        private fun dueStory(storyId: StoryId, dueAt: Instant): AiStory {
            return AiTestFixture.aiStory(storyId = storyId, attachedAt = dueAt.minus(schedule.firstMaxWait))
        }

        @Test
        @DisplayName("예정 시각이 온 story를 이른 순으로 고르고, 맡은 시한이 남은 story와 격리된 story는 건너뛴다")
        fun findEarliestFree() = runBlocking {
            val held = dueStory(AiTestFixture.STORY_ID, now.minusSeconds(60))
            val free = dueStory(AiTestFixture.OTHER_STORY_ID, now)
            val quarantined = AiTestFixture.quarantined(
                dueStory(StoryId.of(UUID.fromString("018f0000-0000-7000-8000-0000000000cc")), now.minusSeconds(120))
            )
            val claim = AiTestFixture.summaryClaim(expiresAt = now.plusSeconds(1))
            storyAdapter.save(held.claimBy(claim, now))
            storyAdapter.save(free)
            storyAdapter.save(quarantined)

            assertNull(storyAdapter.findDue(now.minusMillis(1)))
            assertEquals(free.storyId, storyAdapter.findDue(now)?.storyId)
            assertEquals(held.storyId, storyAdapter.findDue(claim.expiresAt)?.storyId)
        }

        @Test
        @DisplayName("밀린 시간은 예정 시각이 지난 뒤에 기사가 붙은 story면 기사가 붙은 때부터 잰다")
        fun measureDueLagFromArrival() = runBlocking {
            assertNull(storyAdapter.findOldestDueSince(now))
            val summarizedAt = now.minus(Duration.ofHours(5))
            val quiet = AiTestFixture.summarized(AiTestFixture.aiStory(attachedAt = summarizedAt, now = summarizedAt), summarizedAt)
                .accept(snapshot = null, attachedAt = now, schedule = schedule, now = now)
            storyAdapter.save(quiet)

            assertEquals(true, quiet.summaryDueAt?.isBefore(now.minus(Duration.ofHours(1))))
            assertEquals(now, storyAdapter.findOldestDueSince(now))

            val late = now.minus(Duration.ofMinutes(10))
            storyAdapter.save(dueStory(AiTestFixture.OTHER_STORY_ID, late))

            assertEquals(late, storyAdapter.findOldestDueSince(now))
        }

        @Test
        @DisplayName("맡은 시한이 남은 story와 격리된 story는 밀린 시간을 재지 않는다")
        fun skipHeldStoryInDueLag() = runBlocking {
            val due = now.minus(Duration.ofMinutes(10))
            storyAdapter.save(
                dueStory(AiTestFixture.STORY_ID, due).claimBy(AiTestFixture.summaryClaim(expiresAt = now.plusSeconds(1)), now)
            )
            storyAdapter.save(AiTestFixture.quarantined(dueStory(AiTestFixture.OTHER_STORY_ID, due)))

            assertNull(storyAdapter.findOldestDueSince(now))
            assertEquals(due, storyAdapter.findOldestDueSince(now.plusSeconds(1)))
        }

        @Test
        @DisplayName("summaryDueAt index를 쓴다")
        fun useSummaryDueIndex() = runBlocking {
            storyAdapter.save(dueStory(AiTestFixture.STORY_ID, now))

            val chosen = MongoIndexes(mongoTemplate).chosenFor(AiStoryMongoDocument::class, dueQuery(now))

            assertEquals(listOf("ix_stories_summary_due_at"), chosen)
        }

        @Test
        @DisplayName("일련번호 범위 안의 요약할 기사만 센다")
        fun countWithinRange() = runBlocking {
            saveArticles(
                AiTestFixture.storyArticle(newsId = newsId(1), seq = 1),
                AiTestFixture.storyArticle(newsId = newsId(2), seq = 2),
                AiTestFixture.storyArticle(newsId = newsId(3), seq = 3).exclude(AiTestFixture.articleExclusion()),
                AiTestFixture.storyArticle(newsId = newsId(4), seq = 4),
                AiTestFixture.storyArticle(newsId = newsId(5), seq = 5)
            )

            assertEquals(2, articleAdapter.countActive(AiTestFixture.STORY_ID, afterSeq = 1, throughSeq = 4))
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
    @DisplayName("대기 현황 집계")
    inner class Backlog {

        private val earlier = now.minus(Duration.ofMinutes(5))

        @Test
        @DisplayName("격리된 story의 수, 가장 이른 격리 시각, 묶인 기사 수를 센다")
        fun measureQuarantined() = runBlocking {
            assertEquals(QuarantinedStories.NONE, storyAdapter.measureQuarantined())
            val twoPending = AiTestFixture.aiStory().accept(null, now, AiTestFixture.SCHEDULE, now)
            storyAdapter.save(AiTestFixture.quarantined(twoPending, now))
            storyAdapter.save(AiTestFixture.quarantined(AiTestFixture.aiStory(storyId = AiTestFixture.OTHER_STORY_ID), earlier))
            storyAdapter.save(AiTestFixture.aiStory(storyId = StoryId.of(newsId(9))))

            assertEquals(
                QuarantinedStories(count = 2, oldestQuarantinedAt = earlier, pendingArticleCount = 3),
                storyAdapter.measureQuarantined()
            )
        }

        @Test
        @DisplayName("분리 응답을 기다리는 기사와 확인하지 않은 제외 기사를 가장 이른 시각과 함께 센다")
        fun measureArticles() = runBlocking {
            assertEquals(WaitingArticles(count = 0, oldestSince = null), articleAdapter.measureSplitPending())
            saveArticles(
                AiTestFixture.storyArticle(newsId = newsId(1), seq = 1).awaitSplit(AiTestFixture.SPLIT_REQUEST_ID, now),
                AiTestFixture.storyArticle(newsId = newsId(2), seq = 2).awaitSplit("other:2", earlier),
                AiTestFixture.storyArticle(newsId = newsId(3), seq = 3).exclude(AiTestFixture.articleExclusion(earlier)),
                AiTestFixture.storyArticle(newsId = newsId(4), seq = 4).exclude(ArticleExclusion.manual(now)),
                AiTestFixture.storyArticle(newsId = newsId(5), seq = 5)
            )

            assertEquals(WaitingArticles(count = 2, oldestSince = earlier), articleAdapter.measureSplitPending())
            assertEquals(WaitingArticles(count = 1, oldestSince = earlier), articleAdapter.measureUnreviewedExclusions())
        }

        @Test
        @DisplayName("집계마다 대상만 든 index를 쓴다")
        fun useBacklogIndexes() = runBlocking {
            storyAdapter.save(AiTestFixture.aiStory())
            saveArticles(AiTestFixture.storyArticle(newsId = newsId(1), seq = 1))
            val indexes = MongoIndexes(mongoTemplate)

            assertEquals(
                listOf("ix_stories_quarantined_at"),
                indexes.chosenFor(AiStoryMongoDocument::class, Query(quarantinedCriteria()))
            )
            assertEquals(
                listOf("ix_story_articles_split_pending"),
                indexes.chosenFor(AiStoryArticleMongoDocument::class, splitPendingQuery())
            )
            assertEquals(
                listOf("ix_story_articles_excluded"),
                indexes.chosenFor(AiStoryArticleMongoDocument::class, unreviewedQuery())
            )
        }
    }

    @Nested
    @DisplayName("findExcluded()")
    inner class Excluded {

        private fun save(index: Int, exclusion: ArticleExclusion) {
            val article = AiTestFixture.storyArticle(newsId = newsId(index), seq = index.toLong()).exclude(exclusion)
            mongoTemplate.insert(AiStoryArticleMongoDocument.fromDomain(article)).block()
        }

        @Test
        @DisplayName("확인하지 않은 제외를 최근 순으로 읽고, 제외 시각이 같은 기사도 페이지 사이에서 빠지거나 겹치지 않는다")
        fun readByPage() = runBlocking {
            (1..3).forEach { save(it, AiTestFixture.articleExclusion(now)) }
            save(4, AiTestFixture.articleExclusion(now.minusSeconds(60)))
            save(5, ArticleExclusion.manual(now))

            val first = articleAdapter.findExcluded(acknowledged = false, after = null, limit = 2)
            val last = first.last()
            val second = articleAdapter.findExcluded(acknowledged = false, after = ExcludedArticleCursor(now, last.newsId), limit = 5)

            assertEquals(listOf(newsId(3), newsId(2)), first.map { it.newsId })
            assertEquals(listOf(newsId(1), newsId(4)), second.map { it.newsId })
            assertEquals(AiTestFixture.articleExclusion(now), last.exclusion)
            assertEquals(
                listOf(ArticleExclusion.manual(now)),
                articleAdapter.findExcluded(acknowledged = true, after = null, limit = 5).map { it.exclusion }
            )
        }

        @Test
        @DisplayName("첫 페이지도 다음 페이지도 제외 기사의 부분 index로 정렬 없이 읽는다")
        fun useExcludedIndex() = runBlocking {
            save(1, AiTestFixture.articleExclusion(now))
            val indexes = MongoIndexes(mongoTemplate)

            listOf(null, ExcludedArticleCursor(now, newsId(1))).forEach { after ->
                val query = excludedQuery(acknowledged = false, after = after, limit = 5)

                val names = indexes.chosenFor(AiStoryArticleMongoDocument::class, query)
                assertEquals(setOf("ix_story_articles_excluded"), names.toSet())
                assertFalse("SORT" in indexes.stagesFor(AiStoryArticleMongoDocument::class, query))
            }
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
        @DisplayName("읽은 뒤에 관리자가 제외를 확인했으면 아무것도 쓰지 않는다")
        fun writeNothingWhenExclusionAcknowledged() = runBlocking {
            val excluded = article.exclude(AiTestFixture.articleExclusion())
            articleAdapter.openStory(source, excluded)
            val acknowledged = excluded.acknowledgeExclusion(now)
            saveArticles(acknowledged)

            assertFalse(storyAdapter.saveChanges(changesOf(excluded)))

            assertEquals(acknowledged.exclusion, findArticle(newsId(1))?.exclusion)
            assertTrue(storyAdapter.saveChanges(changesOf(acknowledged)))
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

        @Test
        @DisplayName("같은 story를 바꾸는 트랜잭션이 끝나지 않았으면 예외 없이 아무것도 쓰지 않는다")
        fun writeNothingUnderWriteConflict() = runBlocking {
            articleAdapter.openStory(source, article)

            val saved = HeldStoryLock(mongoTemplate, transactionalOperator).during(source) {
                storyAdapter.saveChanges(moves())
            }

            assertFalse(saved)
            assertNull(storyAdapter.findByStoryId(AiTestFixture.OTHER_STORY_ID))
            assertTrue(storyAdapter.saveChanges(moves()))
        }

        private fun changesOf(excluded: AiStoryArticle): StoryArticleChanges {
            return StoryArticleChanges(
                stories = emptyList(),
                articles = listOf(StoryArticleChange(before = excluded, after = excluded.restoreTo(excluded.storyId, seq = 2))),
                outboxes = emptyList()
            )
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
