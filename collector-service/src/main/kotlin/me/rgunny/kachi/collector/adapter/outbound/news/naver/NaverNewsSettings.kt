package me.rgunny.kachi.collector.adapter.outbound.news.naver

/**
 * 키워드로 Naver 뉴스를 검색할 때 쓰는 설정.
 *
 * `kachi.collector.providers.naver`
 */
data class NaverNewsSettings(
    val display: Int,
    val start: Int,
    val sort: String,
    val maxRequestsPerRun: Int
)
