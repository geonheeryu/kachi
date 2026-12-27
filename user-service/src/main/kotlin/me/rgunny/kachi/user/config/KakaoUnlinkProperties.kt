package me.rgunny.kachi.user.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * 카카오 연결 해제 API의 접속 설정.
 *
 * data class면 toString에 어드민 키가 드러난다.
 */
@ConfigurationProperties(prefix = "kachi.user.kakao-unlink")
class KakaoUnlinkProperties(
    val baseUrl: String,
    /** 카카오 서비스 앱의 어드민 키. */
    val adminKey: String,
    val connectTimeout: Duration,
    val readTimeout: Duration
) {
    init {
        // 헤더에 넣을 수 없는 글자가 있으면 HTTP client의 예외 메시지에 키가 드러남
        require(adminKey.isNotEmpty() && adminKey.all { it in '!'..'~' }) {
            "KAKAO_ADMIN_KEY는 공백 없는 ASCII 문자열이어야 합니다"
        }
    }
}
