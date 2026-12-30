package me.rgunny.kachi.notification.routing.application.port.inbound.routing.model

/**
 * 기사 제외 이벤트 1건의 라우팅 입력 모델.
 *
 * (storyId, cutSeq)가 이벤트 하나를 가리킨다.
 */
data class RouteExclusionCommand(
    val storyId: String,
    val cutSeq: Long,
    val keywords: List<String>,
    val articles: List<ExcludedArticle>,
    val pendingArticleCount: Int,
) {
    init {
        require(storyId.isNotBlank()) { "storyId must not be blank" }
        require(cutSeq >= 0) { "cutSeq must not be negative. cutSeq=$cutSeq" }
        require(articles.isNotEmpty()) { "articles must not be empty" }
        require(pendingArticleCount >= 0) { "pendingArticleCount must not be negative" }
    }
}
