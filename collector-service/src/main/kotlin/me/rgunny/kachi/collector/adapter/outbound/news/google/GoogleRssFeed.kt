package me.rgunny.kachi.collector.adapter.outbound.news.google

/**
 * Google News RSS 응답 하나의 `<item>` 요소 수와 그 가운데 title·link를 갖춘 item 목록.
 */
data class GoogleRssFeed(
    val itemCount: Int,
    val items: List<GoogleRssItem>
)
