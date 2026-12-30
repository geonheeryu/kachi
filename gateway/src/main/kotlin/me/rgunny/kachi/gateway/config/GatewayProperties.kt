package me.rgunny.kachi.gateway.config

import java.net.URI
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * gateway가 요청을 전달할 서비스의 주소.
 */
@ConfigurationProperties("kachi.gateway")
data class GatewayProperties(
    val userServiceUrl: URI
) {

    init {
        require(userServiceUrl.scheme in SCHEMES && userServiceUrl.host != null) { INVALID_URL_MESSAGE }
    }

    companion object {
        const val INVALID_URL_MESSAGE = "`kachi.gateway.user-service-url`은 `http://`나 `https://`로 시작하는 주소여야 합니다"
        private val SCHEMES = setOf("http", "https")
    }
}
