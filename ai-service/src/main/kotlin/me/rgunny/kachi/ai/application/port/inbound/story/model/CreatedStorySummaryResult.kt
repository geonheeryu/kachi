package me.rgunny.kachi.ai.application.port.inbound.story.model

import java.time.Instant
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.domain.summary.StorySummaryId

/**
 * 요약 버전이 새로 저장된 결과.
 *
 * [judgedKind]는 LLM이 판정한 종류이고, 저장한 종류인 [developmentKind]와 다를 수 있다.
 * [earliestAttachedAt]은 이번 버전에 실린 기사가 story에 붙은 시각 가운데 가장 이른 것이다.
 * [published]는 발행 대기 이벤트가 outbox에 함께 남았다는 뜻이다.
 */
data class CreatedStorySummaryResult(
    val summaryId: StorySummaryId,
    val storyId: StoryId,
    val version: Long,
    val developmentKind: StoryDevelopmentKind,
    val judgedKind: StoryDevelopmentKind,
    val newArticleCount: Int,
    val published: Boolean,
    val earliestAttachedAt: Instant,
    val createdAt: Instant
) : SummarizeStoryResult
