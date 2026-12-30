package me.rgunny.kachi.ai.domain.summary

import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.PromptVersion
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import java.time.Instant

/**
 * story 하나의 요약 버전 하나.
 *
 * (storyId, version)이 멱등 키다.
 * 버전은 1부터 시작해 1씩 커진다.
 * [fromSeq]부터 [throughSeq]까지가 이 버전이 실은 기사의 일련번호 범위이고, 그 가운데 실린 기사는 [newArticleCount]건이다.
 * [sourceNewsCount]는 이 버전까지 반영된 기사 수 누적이다.
 */
class StorySummary private constructor(
    val id: StorySummaryId,
    val storyId: StoryId,
    val version: Long,
    val keywords: List<AiKeyword>,
    val fromSeq: Long,
    val throughSeq: Long,
    val newArticleCount: Int,
    val sourceNewsCount: Int,
    val title: String,
    val content: String,
    val sentiment: NewsSummarySentiment,
    val developmentKind: StoryDevelopmentKind,
    val provider: LlmProvider,
    /** 요약을 만든 모델(응답이 보고한 모델, 보고가 없으면 요청 모델). */
    val model: String,
    /** 요청에 실은 모델([model]과 다르면 제공자가 대체 모델로 응답). */
    val requestedModel: String,
    val promptVersion: PromptVersion,
    val tokenUsage: TokenUsage,
    val createdAt: Instant
) {

    /** 다음 버전의 전개 종류를 이 버전과 비교해 정하는 함수. */
    fun developmentKindOfNext(
        judged: StoryDevelopmentKind,
        content: String,
        keywords: List<AiKeyword>
    ): StoryDevelopmentKind {
        check(developmentKind == StoryDevelopmentKind.DEVELOPMENT) {
            "DEVELOPMENT 버전만 다음 버전의 전개 종류를 답할 수 있습니다: $developmentKind"
        }
        val sameContent = content.trim() == this.content
        val noNewKeyword = this.keywords.containsAll(keywords)
        if (judged == StoryDevelopmentKind.DEVELOPMENT && sameContent && noNewKeyword) {
            return StoryDevelopmentKind.NO_CHANGE
        }
        return judged
    }

    companion object {

        /**
         * [story]의 열린 라운드가 만든 초안을 다음 버전으로 확정하는 함수.
         *
         * [latest]는 최신 버전, [latestDevelopment]는 가장 최근 `DEVELOPMENT` 버전이다(없으면 null).
         */
        fun ofRound(
            story: AiStory,
            latest: StorySummary?,
            latestDevelopment: StorySummary?,
            createdAt: Instant
        ): StorySummary {
            val round = requireNotNull(story.round) { "열린 라운드가 없습니다: ${story.storyId.value}" }
            val draft = requireNotNull(round.draft) { "초안이 없는 라운드는 버전이 될 수 없습니다: ${story.storyId.value}" }
            require(round.finished) {
                "범위를 모두 읽지 않은 라운드는 버전이 될 수 없습니다: cursor=${round.cursorSeq}, cut=${round.cutSeq}"
            }
            require((latest?.version ?: 0) == story.latestVersion) {
                "최신 버전이 story와 다릅니다: latest=${latest?.version}, story=${story.latestVersion}"
            }
            require((latest == null) == (latestDevelopment == null)) { "버전이 있는 story에는 DEVELOPMENT 버전이 있어야 합니다" }

            return create(
                storyId = story.storyId,
                version = story.nextVersion,
                keywords = story.keywords,
                fromSeq = story.summarizedThroughSeq + 1,
                throughSeq = round.cutSeq,
                newArticleCount = round.coveredCount,
                sourceNewsCount = (latest?.sourceNewsCount ?: 0) + round.coveredCount,
                title = draft.title,
                content = draft.content,
                sentiment = draft.sentiment,
                developmentKind = latestDevelopment
                    ?.developmentKindOfNext(round.kind, draft.content, story.keywords)
                    ?: round.kind,
                provider = draft.provider,
                model = draft.model,
                requestedModel = draft.requestedModel,
                promptVersion = draft.promptVersion,
                tokenUsage = round.tokenUsage,
                createdAt = createdAt
            )
        }

        fun create(
            storyId: StoryId,
            version: Long,
            keywords: List<AiKeyword>,
            fromSeq: Long,
            throughSeq: Long,
            newArticleCount: Int,
            sourceNewsCount: Int,
            title: String,
            content: String,
            sentiment: NewsSummarySentiment,
            developmentKind: StoryDevelopmentKind,
            provider: LlmProvider,
            model: String,
            requestedModel: String,
            promptVersion: PromptVersion,
            tokenUsage: TokenUsage,
            createdAt: Instant
        ): StorySummary {
            require(version >= 1) { "요약 버전은 1 이상이어야 합니다: $version" }
            require(version > 1 || developmentKind == StoryDevelopmentKind.DEVELOPMENT) {
                "첫 버전은 비교할 직전 요약이 없으므로 DEVELOPMENT여야 합니다: $developmentKind"
            }
            require(developmentKind != StoryDevelopmentKind.NEW_STORY) { "다른 사건으로 판정된 기사는 버전에 실을 수 없습니다" }
            require(keywords.isNotEmpty()) { "요약 키워드는 하나 이상이어야 합니다" }
            require(fromSeq in 1..throughSeq) { "요약 범위가 맞지 않습니다: from=$fromSeq, through=$throughSeq" }
            require(newArticleCount in 1..throughSeq - fromSeq + 1) {
                "새 기사 수가 요약 범위를 벗어납니다: new=$newArticleCount, from=$fromSeq, through=$throughSeq"
            }
            require(sourceNewsCount >= newArticleCount) {
                "누적 기사 수는 새 기사 수 이상이어야 합니다: source=$sourceNewsCount, new=$newArticleCount"
            }
            require(title.isNotBlank()) { "요약 제목은 빈 값일 수 없습니다" }
            require(content.isNotBlank()) { "요약 본문은 빈 값일 수 없습니다" }
            require(model.isNotBlank()) { "요약 모델은 빈 값일 수 없습니다" }
            require(requestedModel.isNotBlank()) { "요청 모델은 빈 값일 수 없습니다" }

            return StorySummary(
                id = StorySummaryId.newId(),
                storyId = storyId,
                version = version,
                keywords = keywords.distinct(),
                fromSeq = fromSeq,
                throughSeq = throughSeq,
                newArticleCount = newArticleCount,
                sourceNewsCount = sourceNewsCount,
                title = title.trim(),
                content = content.trim(),
                sentiment = sentiment,
                developmentKind = developmentKind,
                provider = provider,
                model = model,
                requestedModel = requestedModel,
                promptVersion = promptVersion,
                tokenUsage = tokenUsage,
                createdAt = createdAt
            )
        }

        fun restore(
            id: StorySummaryId,
            storyId: StoryId,
            version: Long,
            keywords: List<AiKeyword>,
            fromSeq: Long,
            throughSeq: Long,
            newArticleCount: Int,
            sourceNewsCount: Int,
            title: String,
            content: String,
            sentiment: NewsSummarySentiment,
            developmentKind: StoryDevelopmentKind,
            provider: LlmProvider,
            model: String,
            requestedModel: String,
            promptVersion: PromptVersion,
            tokenUsage: TokenUsage,
            createdAt: Instant
        ): StorySummary {
            return StorySummary(
                id = id,
                storyId = storyId,
                version = version,
                keywords = keywords,
                fromSeq = fromSeq,
                throughSeq = throughSeq,
                newArticleCount = newArticleCount,
                sourceNewsCount = sourceNewsCount,
                title = title,
                content = content,
                sentiment = sentiment,
                developmentKind = developmentKind,
                provider = provider,
                model = model,
                requestedModel = requestedModel,
                promptVersion = promptVersion,
                tokenUsage = tokenUsage,
                createdAt = createdAt
            )
        }
    }
}
