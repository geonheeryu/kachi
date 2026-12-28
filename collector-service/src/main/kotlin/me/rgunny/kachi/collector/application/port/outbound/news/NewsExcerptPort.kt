package me.rgunny.kachi.collector.application.port.outbound.news

import me.rgunny.kachi.collector.domain.NewsExcerpt
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.NewsTitle

/**
 * 제목이 같은 기사의 발췌문 조회를 application 계층에 제공하는 출력 포트.
 */
interface NewsExcerptPort {

    /**
     * 발췌문을 찾는 provider.
     */
    val source: NewsSource

    /**
     * [title]과 제목이 같은 기사의 발췌문을 찾는 함수.
     *
     * 그런 기사가 없으면 null이고, 부르지 못하면 `NewsProviderException`을 던진다.
     */
    suspend fun findByTitle(title: NewsTitle): NewsExcerpt?
}
