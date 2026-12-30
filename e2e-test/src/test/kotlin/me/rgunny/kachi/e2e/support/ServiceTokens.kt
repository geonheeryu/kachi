package me.rgunny.kachi.e2e.support

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat

/** user-service의 internal API를 부르는 호출자마다의 서비스 토큰. */
class ServiceTokens {
    val collector = newToken()
    val ai = newToken()
    val routing = newToken()
    val worker = newToken()
    val gateway = newToken()
    val telegramBinding = newToken()

    /** user-service에 넘길 환경변수로 토큰의 해시를 내는 함수. */
    fun hashEnvironment(): Map<String, String> {
        return mapOf(
            "KACHI_SERVICE_TOKEN_HASH_COLLECTOR" to hash(collector),
            "KACHI_SERVICE_TOKEN_HASH_AI" to hash(ai),
            "KACHI_SERVICE_TOKEN_HASH_ROUTING" to hash(routing),
            "KACHI_SERVICE_TOKEN_HASH_WORKER" to hash(worker),
            "KACHI_SERVICE_TOKEN_HASH_GATEWAY" to hash(gateway),
            "KACHI_SERVICE_TOKEN_HASH_TELEGRAM_BINDING" to hash(telegramBinding)
        )
    }

    private fun newToken(): String = HexFormat.of().formatHex(ByteArray(32).also { SecureRandom().nextBytes(it) })

    private fun hash(token: String): String {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))
    }
}
