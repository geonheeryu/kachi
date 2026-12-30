package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.keyword.ListActiveKeywordsUseCase
import me.rgunny.kachi.user.application.port.inbound.keyword.model.ListActiveKeywordResult
import me.rgunny.kachi.user.domain.KeywordId

/** 활성 키워드 한 건을 돌려주는 유스케이스 대역. */
class FakeListActiveKeywordsUseCase : ListActiveKeywordsUseCase {

    override fun listActiveKeywords(): List<ListActiveKeywordResult> {
        return listOf(ListActiveKeywordResult(keywordId = KeywordId.newId(), canonicalKey = "tesla", displayName = "Tesla"))
    }
}
