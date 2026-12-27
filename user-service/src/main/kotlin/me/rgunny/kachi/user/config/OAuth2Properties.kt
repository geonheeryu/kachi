package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * OAuth2 로그인 설정.
 */
@ConfigurationProperties(prefix = "kachi.oauth2")
data class OAuth2Properties(
    val successRedirectUri: String,
    /** base64로 표기한 32바이트 이상의 쿠키 서명 키. */
    val cookieSecret: String
)
