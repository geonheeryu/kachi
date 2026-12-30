package me.rgunny.kachi.ai.contract

import java.time.Instant

/**
 * ai-service가 요약에서 제외한 기사를 알릴 때 사용하는 이벤트 계약.
 *
 * ([storyId], [cutSeq])가 알림 한 번을 가리키고 재전달된 이벤트도 같은 값이다.
 */
data class AiStoryArticlesExcludedEvent(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val storyId: String,
    /**
     * 제외를 알린 라운드가 읽은 마지막 기사의 순번.
     *
     * 라운드 밖에서 알리면 story에 마지막으로 기록된 기사의 순번이다.
     */
    val cutSeq: Long,
    /** story에 붙은 canonicalKey 목록. */
    val keywords: List<String>,
    /** 아직 알리지 않은 제외 기사 1건 이상. */
    val articles: List<AiExcludedStoryArticle>,
    val pendingArticleCount: Int,
    val occurredAt: Instant
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
