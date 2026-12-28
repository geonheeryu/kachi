package me.rgunny.kachi.collector.application.port.outbound.news

import me.rgunny.kachi.collector.application.port.outbound.news.model.CollectedArticle
import me.rgunny.kachi.collector.domain.CollectedKeyword
import me.rgunny.kachi.collector.domain.NewsSource

/**
 * 외부 뉴스 provider 수집을 application 계층에 제공하는 출력 포트.
 */
interface NewsProviderPort {

    val source: NewsSource

    /**
     * 기사의 내용이 담긴 발췌문을 주는지.
     *
     * `false`인 provider의 발췌문에는 제목과 매체 이름만 있다.
     */
    val providesExcerpt: Boolean

    /**
     * 수집 실행 한 번에 이 provider로 보낼 수 있는 요청 수.
     *
     * 제한이 없으면 null이다.
     */
    val maxRequestsPerRun: Int?

    suspend fun collect(keyword: CollectedKeyword): List<CollectedArticle>
}
