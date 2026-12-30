package me.rgunny.kachi.ai.application.service.summary

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.application.port.outbound.llm.LlmProviderPort
import me.rgunny.kachi.ai.application.port.outbound.llm.model.LlmStorySummaryResult
import me.rgunny.kachi.ai.application.port.outbound.llm.model.PreviousStorySummary
import me.rgunny.kachi.ai.application.port.outbound.llm.model.StorySummaryArticle
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxEventSerializer
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.StorySplitRequestedEvent
import me.rgunny.kachi.ai.application.port.outbound.outbox.model.toOutbox
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryPersistencePort
import me.rgunny.kachi.ai.domain.llm.LlmAttempt
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.story.InputFailureReaction
import me.rgunny.kachi.ai.domain.story.SummaryDraft
import me.rgunny.kachi.ai.domain.story.SummaryRound
import me.rgunny.kachi.ai.domain.story.SummaryRoundPolicy
import me.rgunny.kachi.ai.domain.story.SummaryStep
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 열린 라운드에서 기사 묶음 하나를 요약해 초안에 반영하는 component.
 *
 * 입력 탓이 아닌 [LlmProviderException]은 그대로 던진다.
 */
@Component
class SummaryStepRunner(
    private val llmProviderPort: LlmProviderPort,
    private val writer: ClaimedStoryWriter,
    private val roundCloser: SummaryRoundCloser,
    private val quarantiner: StoryQuarantiner,
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val storySummaryPersistencePort: StorySummaryPersistencePort,
    private val aiOutboxEventSerializer: AiOutboxEventSerializer,
    private val metrics: StorySummaryMetricsPort,
    private val roundPolicy: SummaryRoundPolicy,
    private val workerPolicy: SummaryWorkerPolicy,
    private val clock: Clock
) {

    suspend fun run(story: AiStory): SummaryProgress {
        val round = checkNotNull(story.round) { "열린 라운드가 없습니다: ${story.storyId.value}" }

        // 1. 읽지 않은 기사를 읽는다. 남은 기사가 없으면 라운드를 닫는다.
        val unread = aiStoryArticlePersistencePort.findActive(
            storyId = story.storyId,
            afterSeq = round.cursorSeq,
            throughSeq = round.cutSeq,
            limit = round.stepSize
        )
        if (unread.isEmpty()) {
            return roundCloser.close(story)
        }

        // 2. 초안(없으면 최신 버전)과 함께 넣을 수 있는 만큼 묶어 LLM을 부른다.
        val previous = previousSummaryOf(story, round)
        val batch = batchOf(story, previous, unread)
        val result = try {
            llmProviderPort.summarizeStory(
                keywords = story.keywords,
                previousSummary = previous,
                articles = batch.map(::toLlmArticle)
            )
        } catch (error: LlmProviderException) {
            return reactToCallFailure(story, batch, error)
        }

        // 3. 응답을 초안으로 만들지 못하면 입력 탓 실패로 본다.
        val draft = try {
            draftOf(result)
        } catch (error: IllegalArgumentException) {
            log.warn("Summary draft rejected: storyId={}, reason={}", story.storyId.value, error.message)
            return reactToInputFailure(story, batch, ArticleExclusionReason.INVALID_DRAFT, attempts = emptyList())
        }

        // 4. 다른 사건이면 분리를 요청하고, 아니면 초안에 반영한다.
        val kind = kindOf(story, batch, result.developmentKind)
        if (kind == StoryDevelopmentKind.NEW_STORY) {
            return requestSplit(story, batch)
        }

        return applyStep(
            story,
            batch,
            SummaryStep(
                afterSeq = round.cursorSeq,
                throughSeq = batch.last().seq,
                articleCount = batch.size,
                earliestCollectedAt = batch.minOf { it.collectedAt },
                kind = kind,
                draft = draft,
                tokenUsage = result.metadata.tokenUsage
            )
        )
    }

    /**
     * 한 번에 넣을 기사를 앞에서부터 고르는 함수.
     *
     * 분리가 거절된 기사는 다른 사건이라는 판정을 다르게 다루므로 나머지 기사와 함께 넣지 않는다.
     */
    private fun batchOf(
        story: AiStory,
        previous: PreviousStorySummary?,
        unread: List<AiStoryArticle>
    ): List<AiStoryArticle> {
        val alike = unread.takeWhile { it.split.rejected == unread.first().split.rejected }

        return alike.take(llmProviderPort.fittingArticleCount(story.keywords, previous, alike.map(::toLlmArticle)))
    }

    /**
     * LLM의 판정을 이 묶음에 쓸 종류로 바꾸는 함수.
     *
     * 분리가 거절된 기사는 다시 요청해도 답이 같으므로 이 story의 전개로 싣는다.
     */
    private fun kindOf(
        story: AiStory,
        batch: List<AiStoryArticle>,
        judged: StoryDevelopmentKind
    ): StoryDevelopmentKind {
        val kind = story.stepKindOf(judged)
        val splitRejected = batch.first().split.rejected

        return if (kind == StoryDevelopmentKind.NEW_STORY && splitRejected) StoryDevelopmentKind.DEVELOPMENT else kind
    }

    private suspend fun applyStep(story: AiStory, batch: List<AiStoryArticle>, step: SummaryStep): SummaryProgress {
        return writer.write(story, batch) { current ->
            val now = Instant.now(clock)
            save(before = current, after = current.applyStep(step, now), now = now)
                ?.also { metrics.recordStep(step.kind, step.articleCount) }
        }
    }

    /**
     * 묶음의 기사를 분리 대기로 두고 그 요청을 함께 기록하는 함수.
     */
    private suspend fun requestSplit(story: AiStory, batch: List<AiStoryArticle>): SummaryProgress {
        return writer.write(story, batch) { current ->
            val now = Instant.now(clock)
            val request = StorySplitRequestedEvent(
                storyId = current.storyId.value,
                firstSeq = batch.first().seq,
                newsIds = batch.map { it.newsId },
                requestedAt = now
            )
            val awaiting = batch.map { it.awaitSplit(requestId = request.eventKey, now = now) }
            val progress = save(
                before = current,
                after = current.awaitSplit(awaiting, remainingWithout(current, batch), now),
                now = now,
                articles = batch.zip(awaiting) { before, after -> StoryArticleChange(before = before, after = after) },
                outbox = request.toOutbox(payload = aiOutboxEventSerializer.serialize(request), now = now)
            )
            if (progress != null) {
                metrics.recordStep(StoryDevelopmentKind.NEW_STORY, batch.size)
                log.info("Story split requested: storyId={}, requestId={}, articles={}", current.storyId.value, request.eventKey, batch.size)
            }

            progress
        }
    }

    /**
     * 호출 실패가 입력 탓이면 묶음을 줄이거나 기사를 제외하고, 아니면 [error]를 던지는 함수.
     */
    private suspend fun reactToCallFailure(
        story: AiStory,
        batch: List<AiStoryArticle>,
        error: LlmProviderException
    ): SummaryProgress {
        return when {
            error.allInput -> reactToInputFailure(
                story,
                batch,
                ArticleExclusionReason.INPUT_FAILURE,
                attempts = error.attempts.map(LlmAttempt::of)
            )
            error.inputTooLarge && batch.size > 1 -> shrink(story, batch)
            else -> throw error
        }
    }

    private suspend fun reactToInputFailure(
        story: AiStory,
        batch: List<AiStoryArticle>,
        reason: ArticleExclusionReason,
        attempts: List<LlmAttempt>
    ): SummaryProgress {
        val article = batch.last()
        val round = checkNotNull(story.round) { "열린 라운드가 없습니다: ${story.storyId.value}" }
        val reaction = round.reactionToInputFailure(throughSeq = article.seq, articleCount = batch.size, policy = roundPolicy)
        log.warn(
            "Summary step failed by its input: storyId={}, reason={}, articles={}, throughSeq={}, reaction={}, attempts={}",
            story.storyId.value,
            reason,
            batch.size,
            article.seq,
            reaction,
            attempts
        )

        return when (reaction) {
            InputFailureReaction.SHRINK -> shrink(story, batch)
            InputFailureReaction.RETRY -> writer.write(story, batch) { current ->
                val now = Instant.now(clock)
                save(before = current, after = current.countSingleFailure(article.seq, now), now = now)
            }
            InputFailureReaction.EXCLUDE -> exclude(story, article, reason, attempts)
            InputFailureReaction.QUARANTINE -> writer.write(story, batch) { current ->
                quarantiner.ofInputFailure(current, article, attempts, Instant.now(clock))
            }
        }
    }

    private suspend fun shrink(story: AiStory, batch: List<AiStoryArticle>): SummaryProgress {
        return writer.write(story, batch) { current ->
            val now = Instant.now(clock)
            save(before = current, after = current.shrinkStep(batch.size, now), now = now)
        }
    }

    private suspend fun exclude(
        story: AiStory,
        article: AiStoryArticle,
        reason: ArticleExclusionReason,
        attempts: List<LlmAttempt>
    ): SummaryProgress {
        val batch = listOf(article)

        return writer.write(story, batch) { current ->
            val now = Instant.now(clock)
            val excluded = article.exclude(ArticleExclusion(reason = reason, excludedAt = now, attempts = attempts))

            save(
                before = current,
                after = current.excludeArticle(excluded, remainingWithout(current, batch), now),
                now = now,
                articles = listOf(StoryArticleChange(before = article, after = excluded))
            )?.also { metrics.recordExclusion(reason) }
        }
    }

    /**
     * 맡은 시한을 늦춘 [after]를 기사와 이벤트와 함께 저장하는 함수([before]가 저장된 것과 다르면 null).
     */
    private suspend fun save(
        before: AiStory,
        after: AiStory,
        now: Instant,
        articles: List<StoryArticleChange> = emptyList(),
        outbox: AiOutbox? = null
    ): SummaryProgress? {
        val extended = workerPolicy.extend(after, now)
        val saved = aiStoryPersistencePort.saveChanges(
            StoryArticleChanges(
                stories = listOf(StoryChange(story = extended, expectedVersion = before.version)),
                articles = articles,
                outboxes = listOfNotNull(outbox)
            )
        )

        return if (saved) SummaryContinued(extended) else null
    }

    private suspend fun remainingWithout(story: AiStory, batch: List<AiStoryArticle>) =
        aiStoryArticlePersistencePort.measurePending(
            storyId = story.storyId,
            afterSeq = story.summarizedThroughSeq,
            excluding = batch.map { it.newsId }
        )

    private suspend fun previousSummaryOf(story: AiStory, round: SummaryRound): PreviousStorySummary? {
        round.draft?.let { return PreviousStorySummary(title = it.title, content = it.content) }

        return storySummaryPersistencePort.findLatest(story.storyId)
            ?.let { PreviousStorySummary(title = it.title, content = it.content) }
    }

    private fun toLlmArticle(article: AiStoryArticle): StorySummaryArticle {
        return StorySummaryArticle(
            source = article.source,
            title = article.title,
            excerpt = article.excerpt,
            publishedAt = article.publishedAt
        )
    }

    private fun draftOf(result: LlmStorySummaryResult): SummaryDraft {
        return SummaryDraft(
            title = result.title,
            content = result.content,
            sentiment = result.sentiment,
            provider = result.metadata.provider,
            model = result.metadata.model,
            requestedModel = result.metadata.requestedModel,
            promptVersion = result.metadata.promptVersion
        )
    }

    private companion object {
        val log = LoggerFactory.getLogger(SummaryStepRunner::class.java)
    }
}
