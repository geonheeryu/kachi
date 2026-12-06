package me.rgunny.kachi.collector.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "kachi.collector.providers.naver")
data class NaverNewsProperties(
    val enabled: Boolean,
    val baseUrl: String,
    val newsSearchPath: String,
    val clientId: String,
    val clientSecret: String,
    val display: Int,
    val start: Int,
    val sort: String,
    val connectTimeout: Duration,
    val responseTimeout: Duration,
    val readTimeout: Duration,
    val writeTimeout: Duration,
    val maxInMemorySize: Int,
    val excludedPressCodes: List<String>,
) {
    init {
        excludedPressCodes.forEach { code ->
            require(PRESS_CODE.matches(code)) {
                "Naver News provider excludedPressCodes must be 3-digit codes: $code"
            }
        }
    }

    private companion object {
        // Naver 언론사 코드(oid) 형식
        private val PRESS_CODE = Regex("""^\d{3}$""")
    }
}
