package me.rgunny.kachi.story.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** user-service에서 access token의 공개 키를 받는 요청의 설정. */
@ConfigurationProperties(prefix = "kachi.story.jwk-set")
data class JwkSetProperties(
    val userServiceBaseUrl: String,
    /** 연결과 응답을 저마다 기다리는 시간. */
    val timeout: Duration
) {
    init {
        require(userServiceBaseUrl.isNotBlank()) { "jwk-set user-service-base-url은 비어 있을 수 없습니다" }
    }
}
