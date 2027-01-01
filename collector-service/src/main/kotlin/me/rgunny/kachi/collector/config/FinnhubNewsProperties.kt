package me.rgunny.kachi.collector.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Finnhub 뉴스 API의 접속과 조회 설정.
 *
 * data class면 toString에 API 키가 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.collector.providers.finnhub")
class FinnhubNewsProperties(
    val enabled: Boolean,
    val baseUrl: String,
    val companyNewsPath: String,
    val apiKey: String,
    val lookbackDays: Long,
    val connectTimeout: Duration,
    val responseTimeout: Duration,
    val readTimeout: Duration,
    val writeTimeout: Duration,
    val maxInMemorySize: Int,
)
