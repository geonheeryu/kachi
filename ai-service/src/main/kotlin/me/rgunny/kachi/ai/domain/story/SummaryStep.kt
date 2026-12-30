package me.rgunny.kachi.ai.domain.story

import java.time.Instant
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind

/**
 * 기사 묶음 하나를 초안에 반영한 LLM 호출 한 번의 결과.
 *
 * @property afterSeq 묶음을 읽을 때 라운드가 읽기를 마친 마지막 기사 일련번호
 * @property throughSeq 묶음의 마지막 기사 일련번호
 * @property articleCount 묶음의 기사 수
 * @property earliestCollectedAt 묶음에서 가장 이른 수집 시각
 */
data class SummaryStep(
    val afterSeq: Long,
    val throughSeq: Long,
    val articleCount: Int,
    val earliestCollectedAt: Instant,
    val kind: StoryDevelopmentKind,
    val draft: SummaryDraft,
    val tokenUsage: TokenUsage
) {
    init {
        require(articleCount >= 1) { "묶음의 기사는 1건 이상이어야 합니다: $articleCount" }
        require(kind != StoryDevelopmentKind.NEW_STORY) { "다른 사건으로 판정된 묶음은 초안에 반영할 수 없습니다" }
    }
}
