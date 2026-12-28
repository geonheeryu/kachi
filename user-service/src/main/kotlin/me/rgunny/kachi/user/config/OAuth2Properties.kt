package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * OAuth2 로그인 설정.
 *
 * data class면 toString에 쿠키 서명 키가 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.oauth2")
class OAuth2Properties(
    /** 로그인이 끝난 브라우저를 돌려보낼 frontend 주소. 실패한 때에도 쓴다. */
    val successRedirectUri: String,
    /** base64로 표기한 32바이트 이상의 쿠키 서명 키. */
    val cookieSecret: String
)
