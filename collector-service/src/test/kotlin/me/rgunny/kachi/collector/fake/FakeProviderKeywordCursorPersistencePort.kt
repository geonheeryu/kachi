package me.rgunny.kachi.collector.fake

import me.rgunny.kachi.collector.application.port.outbound.cursor.ProviderKeywordCursorPersistencePort
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource

/**
 * keyword cursor를 메모리에 두는 저장소 fake.
 *
 * [failure]를 걸면 읽기와 쓰기가 그 실패를 던진다.
 */
class FakeProviderKeywordCursorPersistencePort : ProviderKeywordCursorPersistencePort {

    val cursors: MutableMap<NewsSource, CollectedKeyword> = mutableMapOf()
    var failure: Exception? = null

    override suspend fun find(source: NewsSource): CollectedKeyword? {
        failure?.let { throw it }

        return cursors[source]
    }

    override suspend fun save(source: NewsSource, keyword: CollectedKeyword) {
        failure?.let { throw it }
        cursors[source] = keyword
    }
}
