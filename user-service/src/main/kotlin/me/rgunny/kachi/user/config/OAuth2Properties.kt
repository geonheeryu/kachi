package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI

/**
 * OAuth2 로그인 설정.
 *
 * data class면 toString에 쿠키 서명 키가 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.oauth2")
class OAuth2Properties(
    /** 브라우저가 접속하는 gateway의 주소. */
    val gatewayUrl: URI,
    /** base64로 표기한 32바이트 이상의 쿠키 서명 키. */
    val cookieSecret: String
) {

    init {
        require(isOrigin(gatewayUrl) && acceptsSecureCookie(gatewayUrl)) { INVALID_GATEWAY_URL_MESSAGE }
    }

    private fun isOrigin(url: URI): Boolean {
        return url.host != null && url.rawUserInfo == null && url.rawPath.isEmpty() && url.rawQuery == null && url.rawFragment == null
    }

    private fun acceptsSecureCookie(url: URI): Boolean {
        return url.scheme == "https" || (url.scheme == "http" && url.host == "localhost")
    }

    companion object {
        const val INVALID_GATEWAY_URL_MESSAGE =
            "`kachi.oauth2.gateway-url`은 경로가 없는 `https://` 주소나 `http://localhost` 주소여야 합니다"
    }
}
