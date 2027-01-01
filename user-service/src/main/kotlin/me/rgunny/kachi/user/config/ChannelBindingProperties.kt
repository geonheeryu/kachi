package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * 채널 바인딩의 주소 암호화 키와 연결 토큰 만료 시간 설정.
 *
 * data class면 toString에 주소의 암호화 키가 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.user.binding")
class ChannelBindingProperties(
    /** base64로 표기한 32바이트 AES 키. */
    val encryptionKey: String,
    val linkTokenTtl: Duration
)
