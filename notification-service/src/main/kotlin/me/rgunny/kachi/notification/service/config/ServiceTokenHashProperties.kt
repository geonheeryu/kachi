package me.rgunny.kachi.notification.service.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 서비스 토큰의 해시.
 *
 * 값을 바꾸는 동안에는 새 토큰과 옛 토큰의 해시를 함께 둔다.
 * data class면 toString에 해시가 드러난다.
 */
@ConfigurationProperties(prefix = ServiceTokenHashProperties.PREFIX)
class ServiceTokenHashProperties(
    /** 알림 접수 API를 부르는 호출자의 해시(없으면 그 API의 요청을 모두 거부). */
    val notificationRequest: List<String>
) {

    init {
        require(notificationRequest.size <= MAX_HASHES && notificationRequest.all(HASH::matches)) { INVALID_MESSAGE }
        require(notificationRequest.none { it.equals(EMPTY_TOKEN_HASH, ignoreCase = true) }) { EMPTY_TOKEN_MESSAGE }
    }

    companion object {
        const val PREFIX = "kachi.notification.service-token-hashes"
        const val MAX_HASHES = 2
        const val INVALID_MESSAGE = "`$PREFIX`의 값은 16진수 64자의 SHA-256 해시이고 호출자마다 ${MAX_HASHES}개까지입니다"
        const val EMPTY_TOKEN_MESSAGE = "`$PREFIX`에 빈 토큰의 해시가 있습니다. 토큰을 만든 뒤 해시를 다시 계산하십시오"

        /**
         * 빈 문자열의 SHA-256.
         *
         * 설정에 있으면 값이 빈 헤더가 인증된다.
         */
        private const val EMPTY_TOKEN_HASH = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        private val HASH = Regex("[0-9a-fA-F]{64}")
    }
}
