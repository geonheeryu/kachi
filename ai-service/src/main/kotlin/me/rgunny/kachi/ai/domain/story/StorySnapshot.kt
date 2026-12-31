package me.rgunny.kachi.ai.domain.story

import me.rgunny.kachi.ai.domain.keyword.AiKeyword

/**
 * story 이벤트가 실어 온 한 시점의 story 상태.
 *
 * [sourceVersion]은 story의 정본이 0부터 매긴 버전이고 값이 클수록 뒤의 상태다.
 */
data class StorySnapshot(
    val sourceVersion: Long,
    val keywords: List<AiKeyword>,
    val articleCount: Int
) {
    init {
        require(sourceVersion >= 0) { "story 스냅샷의 버전은 0 이상이어야 합니다: $sourceVersion" }
        require(keywords.isNotEmpty()) { "story 키워드는 하나 이상이어야 합니다" }
        require(articleCount >= 1) { "story 기사 수는 1 이상이어야 합니다: $articleCount" }
    }
}
