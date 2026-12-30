package me.rgunny.kachi.ai.application.port.outbound.summary

import java.time.Duration
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind

/**
 * story 요약에서 저장을 마친 일을 세는 출력 포트.
 *
 * 저장에 성공한 뒤에만 부르고, 구현은 예외를 던지지 않는다.
 */
interface StorySummaryMetricsPort {

    /**
     * 기사 [articleCount]건의 묶음 하나와 그 묶음에 쓴 종류를 세는 함수.
     */
    fun recordStep(kind: StoryDevelopmentKind, articleCount: Int)

    /**
     * 요약 버전 하나를 세는 함수.
     *
     * [judged]는 LLM이 판정한 종류이고 [delay]는 가장 오래 기다린 미요약 기사가 붙은 때부터의 시간이다.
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
