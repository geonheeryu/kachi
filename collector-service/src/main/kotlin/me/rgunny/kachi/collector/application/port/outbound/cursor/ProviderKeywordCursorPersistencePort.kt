package me.rgunny.kachi.collector.application.port.outbound.cursor

import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource

/**
 * provider마다 다음 수집 실행에서 처음 부를 키워드(keyword cursor)의 저장소 접근을 application 계층에 제공하는 출력 포트.
 */
interface ProviderKeywordCursorPersistencePort {

    /**
     * [source]의 cursor를 읽는 함수.
     *
     * 저장한 적이 없으면 null이다.
     */
    suspend fun find(source: NewsSource): CollectedKeyword?

    /**
     * [source]의 cursor를 [keyword]로 바꾸는 함수.
     */
    suspend fun save(source: NewsSource, keyword: CollectedKeyword)
}
