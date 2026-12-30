package me.rgunny.kachi.notification.service.config

import java.time.Duration
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * user-service에서 access token의 공개 키를 받는 요청의 설정.
 */
@ConfigurationProperties(prefix = "kachi.notification.jwk-set")
data class JwkSetProperties(
    val userServiceBaseUrl: String,
    /** 연결과 응답을 저마다 기다리는 시간. */
    val timeout: Duration
) {
    init {
        require(userServiceBaseUrl.isNotBlank()) { "jwk-set user-service-base-url must not be blank" }
    }
}
