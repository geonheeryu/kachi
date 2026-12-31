package me.rgunny.kachi.ai.application.port.outbound.summary

import java.time.Duration
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind

/**
 * story 요약에서 저장을 마친 일을 세는 출력 포트.
 *
 * 이미 저장한 요약이 실패로 처리되지 않게 구현은 예외를 던지지 않아야 한다.
 */
interface StorySummaryMetricsPort {

    /**
     * 기사 [articleCount]건의 묶음 하나와 그 묶음에 쓴 종류를 세는 함수.
     */
    fun recordStep(kind: StoryDevelopmentKind, articleCount: Int)

    /**
     * 요약 버전 하나를 쓴 종류, LLM이 판정한 종류, 대기 시간과 함께 세는 함수.
     */
    fun recordVersion(kind: StoryDevelopmentKind, judged: StoryDevelopmentKind, delay: Duration)

    /**
     * 버린 초안 하나를 세는 함수.
     */
    fun recordDiscardedDraft(reason: DraftDiscardReason)

    /**
     * 요약에서 제외한 기사 하나를 세는 함수.
     */
    fun recordExclusion(reason: ArticleExclusionReason)

    /**
     * 요약 대상으로 되돌린 기사 하나를 세는 함수.
     */
    fun recordRestoration()
}
