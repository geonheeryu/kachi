package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.application.port.outbound.keyword.KeywordReaderPort
import me.rgunny.kachi.ai.domain.keyword.AiKeyword

class FakeKeywordReaderPort : KeywordReaderPort {
    var keywords: List<AiKeyword> = emptyList()
    var readCount: Int = 0

    /** 활성 키워드 조회에서 던질 예외(없으면 null). */
    var failure: Throwable? = null

    override suspend fun findActiveKeywords(): List<AiKeyword> {
        readCount += 1
        failure?.let { throw it }

        return keywords
    }
}
