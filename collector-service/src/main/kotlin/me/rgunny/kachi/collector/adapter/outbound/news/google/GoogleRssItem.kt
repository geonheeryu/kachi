package me.rgunny.kachi.collector.adapter.outbound.news.google

/**
 * Google News RSS `<item>` 하나의 태그 텍스트.
 */
data class GoogleRssItem(
    val title: String,
    val link: String,
    val description: String?,
    val pubDate: String?,
    val sourceName: String?
)
