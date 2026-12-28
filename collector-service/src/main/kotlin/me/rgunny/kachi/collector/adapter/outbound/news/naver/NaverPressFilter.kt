package me.rgunny.kachi.collector.adapter.outbound.news.naver

import java.net.URI

/**
 * 제외할 언론사의 Naver 기사를 가려내는 규칙.
 */
class NaverPressFilter(
    private val excludedPressCodes: Set<String>
) {

    fun excludes(item: NaverNewsItem): Boolean {
        val pressCode = pressCodeOf(item.link.orEmpty()) ?: return false
        return pressCode in excludedPressCodes
    }

    /**
     * Naver 뉴스 link에서 언론사 코드(oid)를 읽는 함수.
     *
     * link의 형식이 바뀌면 null이 되어 제외 목록이 적용되지 않는다.
     */
    private fun pressCodeOf(link: String): String? {
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        if (!NAVER_NEWS_HOST.equals(uri.host, ignoreCase = true)) return null

        return ARTICLE_PATH.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1)
    }

    private companion object {
        // 언론사 코드를 path에 싣는 Naver 뉴스 host
        private const val NAVER_NEWS_HOST = "n.news.naver.com"

        // 언론사 코드(oid)와 기사 번호(aid)로 이루어진 기사 path
        private val ARTICLE_PATH = Regex("""^/mnews/article/(\d+)/(\d+)$""")
    }
}
