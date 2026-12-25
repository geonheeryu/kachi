package me.rgunny.kachi.collector.application.port.inbound.collection.model

import me.rgunny.kachi.collector.domain.CollectionRun
import me.rgunny.kachi.collector.domain.CollectionTargetType
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderCollectionResult
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * 끝난 수집 실행에서 provider별 결과를 옮기는 [CollectionRunResult.from] 단위 테스트.
 */
@DisplayName("CollectionRunResult")
class CollectionRunResultTest {

    @Test
    @DisplayName("provider별 조회·저장·중복 수를 싣고 실패한 provider의 수는 0이다")
    fun carryProviderResults() {
        val run = completedRun(
            ProviderCollectionResult.success(
                source = NewsSource.NAVER,
                fetchedCount = 5,
                savedCount = 3,
                duplicateCount = 2
            ),
            ProviderCollectionResult.failure(NewsSource.GOOGLE, ProviderFailureReason.TIMEOUT, "timeout")
        )

        val result = CollectionRunResult.from(run)

        assertEquals(
            listOf(
                ProviderRunResult(
                    source = NewsSource.NAVER,
                    fetchedCount = 5,
                    savedCount = 3,
                    duplicateCount = 2
                ),
                ProviderRunResult(
                    source = NewsSource.GOOGLE,
                    fetchedCount = 0,
                    savedCount = 0,
                    duplicateCount = 0
                )
            ),
            result.providerResults
        )
    }

    @Test
    @DisplayName("provider 결과의 순서를 수집 실행의 순서대로 둔다")
    fun keepProviderOrder() {
        val run = completedRun(
            ProviderCollectionResult.success(NewsSource.FINNHUB, fetchedCount = 1, savedCount = 1, duplicateCount = 0),
            ProviderCollectionResult.success(NewsSource.GOOGLE, fetchedCount = 2, savedCount = 2, duplicateCount = 0),
            ProviderCollectionResult.success(NewsSource.NAVER, fetchedCount = 3, savedCount = 3, duplicateCount = 0)
        )

        val result = CollectionRunResult.from(run)

        assertEquals(
            run.providerResults.map { it.source },
            result.providerResults.map { it.source }
        )
    }

    private fun completedRun(vararg providerResults: ProviderCollectionResult): CollectionRun {
        return CollectionRun.start(
            targetType = CollectionTargetType.NEWS,
            requestedKeywords = 1,
            startedAt = CollectorTestFixture.NOW
        ).complete(providerResults.toList(), CollectorTestFixture.NOW)
    }
}
