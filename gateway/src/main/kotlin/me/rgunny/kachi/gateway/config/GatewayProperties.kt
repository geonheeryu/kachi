package me.rgunny.kachi.gateway.config

import java.net.URI
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * gateway가 부르는 서비스의 주소와 서비스 토큰.
 *
 * data class면 toString에 토큰이 드러난다.
 */
@ConfigurationProperties("kachi.gateway")
class GatewayProperties(
    val userServiceUrl: URI,
    val notificationServiceUrl: URI,
    val serviceToken: String
) {

    init {
        require(isServiceUrl(userServiceUrl)) { INVALID_USER_SERVICE_URL_MESSAGE }
        require(isServiceUrl(notificationServiceUrl)) { INVALID_NOTIFICATION_SERVICE_URL_MESSAGE }
        require(serviceToken.isNotBlank()) { BLANK_TOKEN_MESSAGE }
    }

    private fun isServiceUrl(url: URI): Boolean = url.scheme in SCHEMES && url.host != null && url.path in ROOT_PATHS

    companion object {
        const val INVALID_NOTIFICATION_SERVICE_URL_MESSAGE =
            "`kachi.gateway.notification-service-url`은 `http://`나 `https://`로 시작하고 경로가 없는 주소여야 합니다"
        const val INVALID_USER_SERVICE_URL_MESSAGE =
            "`kachi.gateway.user-service-url`은 `http://`나 `https://`로 시작하고 경로가 없는 주소여야 합니다"
        const val BLANK_TOKEN_MESSAGE = "`kachi.gateway.service-token`(`KACHI_SERVICE_TOKEN_GATEWAY`)이 비어 있습니다"
        private val SCHEMES = setOf("http", "https")
        private val ROOT_PATHS = setOf("", "/")
    }
}
