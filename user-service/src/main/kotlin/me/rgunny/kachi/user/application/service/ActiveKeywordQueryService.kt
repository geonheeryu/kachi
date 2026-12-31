package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.inbound.keyword.ListActiveKeywordsUseCase
import me.rgunny.kachi.user.application.port.inbound.keyword.model.ListActiveKeywordResult
import me.rgunny.kachi.user.application.port.outbound.keyword.KeywordPersistencePort
import org.springframework.stereotype.Service

/**
 * 수집·요약 대상 키워드를 조회하는 서비스.
 */
@Service
class ActiveKeywordQueryService(
    private val keywordPersistencePort: KeywordPersistencePort
) : ListActiveKeywordsUseCase {

    override fun listActiveKeywords(): List<ListActiveKeywordResult> {
        return keywordPersistencePort.findAllWithEnabledSubscription()
            .sortedBy { it.canonicalKey.value }
            .map(ListActiveKeywordResult::from)
    }
}
