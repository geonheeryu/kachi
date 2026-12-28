package me.rgunny.kachi.collector.adapter.outbound.news.naver

import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.web.reactive.function.client.WebClient

/**
 * Naver Search API의 뉴스 검색을 부르는 client.
 */
class NaverNewsSearchClient(
    private val webClient: WebClient,
    private val newsSearchPath: String,
    private val clientId: String,
    private val clientSecret: String
) {

    suspend fun search(query: String, display: Int, start: Int, sort: String): List<NaverNewsItem> {
        return webClient.get()
            .uri { uriBuilder ->
                uriBuilder
                    .path(newsSearchPath)
                    // 검색어의 특수 문자까지 인코딩하는 URI 변수 (`+`는 공백이 되고 중괄호는 변수로 읽힘)
                    .queryParam("query", "{query}")
                    .queryParam("display", display)
                    .queryParam("start", start)
                    .queryParam("sort", sort)
                    .build(query)
            }
            .header(NAVER_CLIENT_ID_HEADER, clientId)
            .header(NAVER_CLIENT_SECRET_HEADER, clientSecret)
            .retrieve()
            .bodyToMono(NaverNewsSearchResponse::class.java)
            .awaitSingle()
            .items
            .orEmpty()
    }

    private companion object {
        const val NAVER_CLIENT_ID_HEADER = "X-Naver-Client-Id"
        const val NAVER_CLIENT_SECRET_HEADER = "X-Naver-Client-Secret"
    }
}
