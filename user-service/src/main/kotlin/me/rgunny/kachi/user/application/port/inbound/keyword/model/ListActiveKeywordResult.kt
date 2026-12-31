package me.rgunny.kachi.user.application.port.inbound.keyword.model

import me.rgunny.kachi.user.domain.Keyword
import me.rgunny.kachi.user.domain.KeywordId

/**
 * 활성 키워드 한 건.
 */
data class ListActiveKeywordResult(
    val keywordId: KeywordId,
    val canonicalKey: String,
    val displayName: String
) {

    companion object {

        fun from(keyword: Keyword): ListActiveKeywordResult {
            return ListActiveKeywordResult(
                keywordId = keyword.id,
                canonicalKey = keyword.canonicalKey.value,
                displayName = keyword.displayName.value
            )
        }
    }
}
