package me.rgunny.kachi.collector.adapter.outbound.persistence.cursor

import me.rgunny.kachi.collector.domain.CollectedKeyword
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document

/**
 * provider 하나의 keyword cursor를 담는 document.
 */
@Document(collection = "provider_keyword_cursors")
data class ProviderKeywordCursorMongoDocument(
    @Id val source: String,
    val keyword: String
) {
    fun toCollectedKeyword(): CollectedKeyword {
        return CollectedKeyword.of(keyword)
    }
}
