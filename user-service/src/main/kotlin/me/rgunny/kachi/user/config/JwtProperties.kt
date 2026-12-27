package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * 로그인 토큰 설정.
 *
 * data class면 toString에 토큰을 서명하는 개인 키가 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.jwt")
class JwtProperties(
    /** 토큰을 서명하는 RSA 개인 키(PKCS#8 DER의 base64 표기). */
    val privateKey: String,
    /** 서명 키를 바꾸는 동안 함께 쓸 공개 키(SubjectPublicKeyInfo DER의 base64 표기). */
    val additionalPublicKeys: List<String>,
    val accessTokenTtl: Duration,
    val refreshTokenTtl: Duration,
)
