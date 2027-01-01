package me.rgunny.kachi.collector.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Naver 뉴스 검색 API의 접속과 조회 설정.
 *
 * data class면 toString에 client secret이 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.collector.providers.naver")
class NaverNewsProperties(
    val enabled: Boolean,
    val baseUrl: String,
    val newsSearchPath: String,
    val clientId: String,
    val clientSecret: String,
    val display: Int,
    val start: Int,
    val sort: String,
    val requestInterval: Duration,
    val maxRequestsPerRun: Int,
    val connectTimeout: Duration,
    val responseTimeout: Duration,
    val readTimeout: Duration,
    val writeTimeout: Duration,
    val maxInMemorySize: Int,
    val excludedPressCodes: List<String>,
)
