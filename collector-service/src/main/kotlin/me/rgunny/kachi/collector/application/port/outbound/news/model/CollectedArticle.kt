package me.rgunny.kachi.collector.application.port.outbound.news.model

import me.rgunny.kachi.collector.domain.NewsSource
import java.time.Instant

/**
 * provider adapter가 application 계층에 넘기는 수집 기사(HTML 제거 같은 형식 정리는 끝난 상태).
 */
data class CollectedArticle(
    val source: NewsSource,
    val title: String,
    val excerpt: String,
    val url: String,
    val language: String,
    val publishedAt: Instant
)
