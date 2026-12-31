package me.rgunny.kachi.collector.domain

import java.time.Instant

/**
 * provider에서 받은 기사 한 건.
 */
class News private constructor(
    val id: NewsId,
    val source: NewsSource,
    val title: NewsTitle,
    val excerpt: NewsExcerpt,
    val url: NewsUrl,
    val urlHash: String,
    val language: NewsLanguage,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val matchedKeywords: List<CollectedKeyword>
) {
    companion object {

        fun create(
            source: NewsSource,
            title: NewsTitle,
            excerpt: NewsExcerpt,
            url: NewsUrl,
            language: NewsLanguage,
            publishedAt: Instant,
            collectedAt: Instant,
            matchedKeywords: List<CollectedKeyword>
        ): News {
            require(matchedKeywords.isNotEmpty()) { "매칭 키워드는 하나 이상이어야 합니다" }

            return News(
                id = NewsId.newId(),
                source = source,
                title = title,
                excerpt = excerpt,
                url = url,
                urlHash = url.hash,
                language = language,
                publishedAt = publishedAt,
                collectedAt = collectedAt,
                matchedKeywords = matchedKeywords.distinct()
            )
        }
    }
}
