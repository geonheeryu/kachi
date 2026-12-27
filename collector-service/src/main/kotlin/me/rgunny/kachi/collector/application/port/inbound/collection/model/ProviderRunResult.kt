package me.rgunny.kachi.collector.application.port.inbound.collection.model

import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderCollectionResult

/**
 * 수집 실행 하나에서 provider 하나가 낸 조회·저장·중복 수.
 */
data class ProviderRunResult(
    val source: NewsSource,
    val fetchedCount: Int,
    val savedCount: Int,
    val duplicateCount: Int
) {

    companion object {

        fun from(result: ProviderCollectionResult): ProviderRunResult {
            return ProviderRunResult(
                source = result.source,
                fetchedCount = result.fetchedCount,
                savedCount = result.savedCount,
                duplicateCount = result.duplicateCount
            )
        }
    }
}
