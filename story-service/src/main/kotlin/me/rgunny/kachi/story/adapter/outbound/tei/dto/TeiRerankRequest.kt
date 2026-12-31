package me.rgunny.kachi.story.adapter.outbound.tei.dto

/**
 * `POST /rerank` 요청 본문([raw_scores]가 false면 서버가 0~1 점수로 답함).
 */
data class TeiRerankRequest(
    val query: String,
    val texts: List<String>,
    val raw_scores: Boolean = false,
    val truncate: Boolean = true
)
