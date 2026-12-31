package me.rgunny.kachi.collector.adapter.outbound.news

import org.springframework.web.util.HtmlUtils

/**
 * provider가 HTML로 준 제목·설명을 평문으로 바꾸는 변환기.
 */
object HtmlText {
    private val TAG = Regex("<[^>]+>")
    private val WHITESPACE = Regex("[\\s\\p{Z}]+")

    fun toPlain(html: String): String {
        return HtmlUtils.htmlUnescape(html)
            .replace(TAG, "")
            .replace(WHITESPACE, " ")
            .trim()
    }
}
