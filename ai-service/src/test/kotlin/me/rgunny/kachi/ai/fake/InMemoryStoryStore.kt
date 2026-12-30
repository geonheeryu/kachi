package me.rgunny.kachi.ai.fake

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor
import me.rgunny.kachi.ai.application.port.outbound.story.model.QuarantinedStories
import me.rgunny.kachi.ai.application.port.outbound.story.model.RecordStoryArticleOutcome
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryMerge
import me.rgunny.kachi.ai.application.port.outbound.story.model.WaitingArticles
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryPersistencePort
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.PendingArticles
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StoryTitleKey
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.domain.summary.StorySummary

/**
 * story 상태·기사 사본·요약 버전 포트 셋을 한 저장 상태로 구현하는 fake.
 *
 * [beforeWrite]는 워커가 맡은 story를 저장하기 직전에, [beforeFindStory]는 story 하나를 읽기 직전에 불린다.
 * [attachOutcomeOverride]·[saveVersionResult]·[mergeResult]가 있으면 저장 상태와 무관하게 그 값을 돌려준다.
 */
class InMemoryStoryStore :
    AiStoryPersistencePort,
    AiStoryArticlePersistencePort,
    StorySummaryPersistencePort {

    val stories = mutableMapOf<StoryId, AiStory>()
    val articles = mutableMapOf<UUID, AiStoryArticle>()
    val summaries = mutableListOf<StorySummary>()
    val outboxes = mutableListOf<AiOutbox>()
    val closedQuarantines = mutableListOf<StoryQuarantine>()
    var beforeWrite: (AiStory) -> Unit = {}
    var beforeFindStory: () -> Unit = {}
    var attachOutcomeOverride: RecordStoryArticleOutcome? = null
    var saveVersionResult: Boolean? = null
    var mergeResult: Boolean? = null

    override suspend fun findByStoryId(storyId: StoryId): AiStory? {
        beforeFindStory()

        return stories[storyId]
    }

    override suspend fun save(story: AiStory): AiStory {
        check(story.storyId !in stories) { "story가 이미 있습니다: ${story.storyId.value}" }
        stories[story.storyId] = story

        return story
    }

    override suspend fun update(story: AiStory, expectedVersion: Long): Boolean {
        beforeWrite(story)
        if (stories[story.storyId]?.version != expectedVersion) {
            return false
        }
        stories[story.storyId] = story

        return true
    }

    override suspend fun findOldestPendingAt(): Instant? {
        return stories.values
            .filter { !it.quarantined }
            .mapNotNull { it.oldestPendingAt }
            .minOrNull()
    }

    override suspend fun findDue(now: Instant): AiStory? {
        return stories.values
            .filter { it.dueAndFree(now) }
            .minByOrNull { checkNotNull(it.summaryDueAt) }
    }

    override suspend fun findOldestDueSince(now: Instant): Instant? {
        return stories.values
            .filter { it.dueAndFree(now) }
            .minOfOrNull { listOfNotNull(it.summaryDueAt, it.oldestPendingAt).max() }
    }

    override suspend fun measureQuarantined(): QuarantinedStories {
        val quarantined = stories.values.filter { it.quarantined }

        return QuarantinedStories(
            count = quarantined.size,
            oldestQuarantinedAt = quarantined.mapNotNull { it.quarantinedAt }.minOrNull(),
            pendingArticleCount = quarantined.sumOf { it.pendingCount }
        )
    }

    override suspend fun merge(merge: StoryMerge): Boolean {
        mergeResult?.let { return it }
        val absorbed = merge.absorbed.story
        val absorbing = merge.absorbing.story
        if (!matches(merge.absorbed) || !matches(merge.absorbing) || !merge.splitPendings.all(::matches)) {
            return false
        }

        stories[absorbed.storyId] = absorbed
        stories[absorbing.storyId] = absorbing
        merge.splitPendings.forEach { articles[it.after.newsId] = it.after }
        articles.replaceAll { _, article ->
            if (article.movesByMerge(absorbed)) article.moveByMerge(absorbing.storyId, article.seq + merge.seqOffset) else article
        }
        merge.closedQuarantine?.let(closedQuarantines::add)
        merge.exclusionNotice?.let(outboxes::add)

        return true
    }

    override suspend fun saveChanges(changes: StoryArticleChanges): Boolean {
        mergeResult?.let { return it }
        if (!changes.stories.all(::matches) || !changes.articles.all(::matches)) {
            return false
        }

        changes.stories.forEach { stories[it.story.storyId] = it.story }
        changes.articles.forEach { articles[it.after.newsId] = it.after }
        outboxes += changes.outboxes

        return true
    }

    override suspend fun openStory(story: AiStory, article: AiStoryArticle): RecordStoryArticleOutcome {
        duplicatedOutcome(article)?.let { return it }
        if (story.storyId in stories) {
            return RecordStoryArticleOutcome.STORY_CHANGED
        }
        stories[story.storyId] = story
        articles[article.newsId] = article

        return RecordStoryArticleOutcome.RECORDED
    }

    override suspend fun attach(
        article: AiStoryArticle,
        story: AiStory,
        expectedVersion: Long
    ): RecordStoryArticleOutcome {
        attachOutcomeOverride?.let { return it }
        duplicatedOutcome(article)?.let { return it }
        if (stories[story.storyId]?.version != expectedVersion) {
            return RecordStoryArticleOutcome.STORY_CHANGED
        }
        stories[story.storyId] = story
        articles[article.newsId] = article

        return RecordStoryArticleOutcome.RECORDED
    }

    override suspend fun findActive(
        storyId: StoryId,
        afterSeq: Long,
        throughSeq: Long,
        limit: Int
    ): List<AiStoryArticle> {
        return articles.values
            .filter { it.activeIn(storyId, afterSeq) && it.seq <= throughSeq }
            .sortedBy { it.seq }
            .take(limit)
    }

    override suspend fun findByNewsIds(newsIds: Collection<UUID>): List<AiStoryArticle> {
        return articles.values.filter { it.newsId in newsIds }
    }

    override suspend fun findSplitPending(storyId: StoryId): List<AiStoryArticle> {
        return articles.values.filter { it.storyId == storyId && it.awaitingSplit }.sortedBy { it.seq }
    }

    override suspend fun measurePending(
        storyId: StoryId,
        afterSeq: Long,
        excluding: Collection<UUID>
    ): PendingArticles {
        val pending = articles.values.filter { it.activeIn(storyId, afterSeq) && it.newsId !in excluding }

        return PendingArticles(count = pending.size, oldestAttachedAt = pending.minOfOrNull { it.attachedAt })
    }

    override suspend fun countActive(storyId: StoryId, afterSeq: Long, throughSeq: Long): Int {
        return articles.values.count { it.activeIn(storyId, afterSeq) && it.seq <= throughSeq }
    }

    override suspend fun measureSplitPending(): WaitingArticles {
        val pending = articles.values.filter { it.awaitingSplit }

        return WaitingArticles(count = pending.size, oldestSince = pending.mapNotNull { it.split.requestedAt }.minOrNull())
    }

    override suspend fun measureUnreviewedExclusions(): WaitingArticles {
        val unreviewed = articles.values.mapNotNull { it.exclusion }.filter { it.acknowledgedAt == null }

        return WaitingArticles(count = unreviewed.size, oldestSince = unreviewed.minOfOrNull { it.excludedAt })
    }

    override suspend fun findExcluded(
        acknowledged: Boolean,
        after: ExcludedArticleCursor?,
        limit: Int
    ): List<AiStoryArticle> {
        val lastRead = after?.let { it.excludedAt to it.newsId }

        return articles.values
            .filter { it.exclusion != null && (it.exclusion?.acknowledgedAt != null) == acknowledged }
            .map { checkNotNull(it.exclusion).excludedAt to it }
            .sortedWith(compareByDescending<Pair<Instant, AiStoryArticle>> { it.first }.thenByDescending { it.second.newsId })
            .filter { (excludedAt, article) ->
                lastRead == null || compareValuesBy(excludedAt to article.newsId, lastRead, { it.first }, { it.second }) < 0
            }
            .take(limit)
            .map { it.second }
    }

    override suspend fun existsTitle(storyId: StoryId, titleKey: StoryTitleKey): Boolean {
        return articles.values.any { it.activeIn(storyId, afterSeq = 0) && it.titleKey == titleKey }
    }

    override suspend fun findLatest(storyId: StoryId): StorySummary? {
        return findByStory(storyId, limit = 1).firstOrNull()
    }

    override suspend fun findByStory(storyId: StoryId, limit: Int): List<StorySummary> {
        return summaries
            .filter { it.storyId == storyId }
            .sortedByDescending { it.version }
            .take(limit)
    }

    override suspend fun findLatestDevelopment(storyId: StoryId): StorySummary? {
        return summaries
            .filter { it.storyId == storyId && it.developmentKind == StoryDevelopmentKind.DEVELOPMENT }
            .maxByOrNull { it.version }
    }

    override suspend fun saveVersion(
        summary: StorySummary,
        story: AiStory,
        expectedStoryVersion: Long,
        outboxes: List<AiOutbox>
    ): Boolean {
        beforeWrite(story)
        saveVersionResult?.let { return it }
        if (summaries.any { it.storyId == summary.storyId && it.version == summary.version }) {
            return false
        }
        if (stories[story.storyId]?.version != expectedStoryVersion) {
            return false
        }

        stories[story.storyId] = story
        summaries += summary
        this.outboxes += outboxes

        return true
    }

    private fun duplicatedOutcome(article: AiStoryArticle): RecordStoryArticleOutcome? {
        val saved = articles[article.newsId] ?: return null

        return if (saved.storyId == article.storyId) RecordStoryArticleOutcome.DUPLICATED else RecordStoryArticleOutcome.IN_OTHER_STORY
    }

    private fun AiStory.dueAndFree(now: Instant): Boolean {
        return summaryDueAt?.isAfter(now) == false && claim?.expired(now) != false
    }

    private fun AiStoryArticle.activeIn(storyId: StoryId, afterSeq: Long): Boolean {
        return this.storyId == storyId && status == AiStoryArticleStatus.ACTIVE && seq > afterSeq
    }

    private fun AiStoryArticle.movesByMerge(absorbed: AiStory): Boolean {
        return storyId == absorbed.storyId &&
            status in setOf(AiStoryArticleStatus.ACTIVE, AiStoryArticleStatus.EXCLUDED) &&
            seq > absorbed.summarizedThroughSeq
    }

    private fun matches(change: StoryChange): Boolean = stories[change.story.storyId]?.version == change.expectedVersion

    private fun matches(change: StoryArticleChange): Boolean {
        val saved = articles[change.before.newsId] ?: return false

        return saved.storyId == change.before.storyId &&
            saved.seq == change.before.seq &&
            saved.status == change.before.status &&
            saved.exclusion?.acknowledgedAt == change.before.exclusion?.acknowledgedAt
    }
}
