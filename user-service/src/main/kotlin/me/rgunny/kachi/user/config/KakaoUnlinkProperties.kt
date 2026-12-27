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
        // 환경변수가 없으면 값이 `${KAKAO_ADMIN_KEY}` 글자 그대로 들어옴
        require(ADMIN_KEY.matches(adminKey)) { "KAKAO_ADMIN_KEY는 영문자, 숫자, -, _로 이루어져야 합니다" }
    }

    companion object {
        private val ADMIN_KEY = Regex("[0-9A-Za-z_-]+")
    }
}
