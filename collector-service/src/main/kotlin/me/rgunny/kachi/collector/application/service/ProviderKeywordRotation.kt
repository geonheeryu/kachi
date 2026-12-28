package me.rgunny.kachi.collector.application.service

import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.application.port.outbound.cursor.ProviderKeywordCursorPersistencePort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 요청 수가 제한된 provider가 지난 실행에서 부르지 못한 키워드부터 부르게 하는 규칙.
 *
 * cursor를 읽거나 쓰지 못해도 수집은 처음 키워드부터 계속한다.
 */
@Component
class ProviderKeywordRotation(
    private val cursorPersistencePort: ProviderKeywordCursorPersistencePort
) {

    /**
     * [keywords]를 값 순으로 놓고 cursor부터 한 바퀴 도는 순서로 만드는 함수.
     *
     * cursor의 키워드가 없어졌으면 그다음 키워드부터 시작한다.
     */
    suspend fun order(source: NewsSource, keywords: List<CollectedKeyword>): List<CollectedKeyword> {
        val sorted = keywords.sortedBy { it.value }
        val cursor = findCursor(source) ?: return sorted
        val start = sorted.indexOfFirst { it.value >= cursor.value }.coerceAtLeast(0)

        return sorted.drop(start) + sorted.take(start)
    }

    suspend fun startNextRunFrom(source: NewsSource, keyword: CollectedKeyword) {
        try {
            cursorPersistencePort.save(source, keyword)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            log.warn("Keyword cursor save failed: source={}, error={}", source, exception.message)
        }
    }

    private suspend fun findCursor(source: NewsSource): CollectedKeyword? {
        return try {
            cursorPersistencePort.find(source)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            log.warn("Keyword cursor read failed, starting from the first keyword: source={}, error={}", source, exception.message)
            null
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(ProviderKeywordRotation::class.java)
    }
}
