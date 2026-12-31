package me.rgunny.kachi.collector.adapter.outbound.news.finnhub

/**
 * Finnhub News provider가 보는 조회 설정과 credential.
 *
 * data class면 toString에 API 키가 드러난다.
 */
class FinnhubNewsSettings(
    val companyNewsPath: String,
    val apiKey: String,
    val lookbackDays: Long
)
