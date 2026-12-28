package me.rgunny.kachi.collector.adapter.outbound.news.google

import java.time.Duration

/**
 * Google News RSS provider가 보는 검색 설정.
 *
 * `kachi.collector.providers.google`, `kachi.collector.news.max-age`
 */
data class GoogleNewsSettings(
    val rssSearchPath: String,
    val languageCode: String,
    val countryCode: String,
    /** 검색할 기사의 발행 뒤 경과 시간 상한. */
    val searchPeriod: Duration
)
