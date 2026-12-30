package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceCaller
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * internal API를 부르는 호출자마다의 서비스 토큰 해시.
 *
 * 값을 바꾸는 동안에는 새 토큰과 옛 토큰의 해시를 함께 둔다.
 * data class면 toString에 해시가 드러난다.
 */
@ConfigurationProperties(prefix = ServiceTokenHashProperties.PREFIX)
class ServiceTokenHashProperties(
    val collector: List<String>,
    val ai: List<String>,
    val routing: List<String>,
    val worker: List<String>,
    val gateway: List<String>,
    /** Telegram 연결 API를 부르는 호출자의 해시(없으면 그 API의 요청을 모두 거부). */
    val telegramBinding: List<String>
) {

    init {
        require(listOf(collector, ai, routing, worker, gateway).none { it.isEmpty() }) { MISSING_MESSAGE }
        val hashes = byCaller().values
        require(hashes.all { it.size <= MAX_HASHES && it.all(HASH::matches) }) { INVALID_MESSAGE }
        require(hashes.flatten().none { it.equals(EMPTY_TOKEN_HASH, ignoreCase = true) }) { EMPTY_TOKEN_MESSAGE }
        require(hashes.flatten().map(String::lowercase).let { it.size == it.toSet().size }) { DUPLICATE_MESSAGE }
    }

    fun byCaller(): Map<ServiceCaller, List<String>> {
        return mapOf(
            ServiceCaller.COLLECTOR to collector,
            ServiceCaller.AI to ai,
            ServiceCaller.ROUTING to routing,
            ServiceCaller.WORKER to worker,
            ServiceCaller.GATEWAY to gateway,
            ServiceCaller.TELEGRAM_BINDING to telegramBinding
        )
    }

    companion object {
        const val PREFIX = "kachi.service-token-hashes"
        const val MAX_HASHES = 2
        const val MISSING_MESSAGE = "서비스 토큰의 해시가 없습니다. `$PREFIX`의 collector, ai, routing, worker, gateway를 지정하십시오"
        const val INVALID_MESSAGE = "`$PREFIX`의 값은 16진수 64자의 SHA-256 해시이고 호출자마다 ${MAX_HASHES}개까지입니다"
        const val DUPLICATE_MESSAGE = "`$PREFIX`에 같은 해시가 두 번 있습니다"
        const val EMPTY_TOKEN_MESSAGE = "`$PREFIX`에 빈 토큰의 해시가 있습니다. 토큰을 만든 뒤 해시를 다시 계산하십시오"

        /**
         * 빈 문자열의 SHA-256.
         *
         * 설정에 있으면 값이 빈 헤더가 그 호출자로 인증된다.
         */
        private const val EMPTY_TOKEN_HASH = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        private val HASH = Regex("[0-9a-fA-F]{64}")
    }
}
