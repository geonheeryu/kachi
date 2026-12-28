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
        require(userServiceUrl.isAbsolute) { "kachi.gateway.user-service-url은 http://로 시작하는 주소여야 합니다" }
    }
}
