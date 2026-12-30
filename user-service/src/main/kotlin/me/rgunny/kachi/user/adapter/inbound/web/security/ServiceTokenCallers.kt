package me.rgunny.kachi.user.adapter.inbound.web.security

import java.security.MessageDigest
import java.util.HexFormat

/**
 * 서비스 토큰의 해시로 호출자를 찾는 타입.
 *
 * 해시는 토큰 문자열의 SHA-256을 16진수로 적은 값이다.
 */
class ServiceTokenCallers(
    hashes: Map<ServiceCaller, List<String>>
) {

    private val digests: List<Pair<ServiceCaller, ByteArray>> =
        hashes.flatMap { (caller, values) -> values.map { caller to HexFormat.of().parseHex(it) } }

    /** 토큰의 호출자(모르는 토큰이면 null)를 찾는 함수. */
    fun find(token: String): ServiceCaller? {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())

        return digests.filter { (_, known) -> MessageDigest.isEqual(known, digest) }.firstOrNull()?.first
    }
}
