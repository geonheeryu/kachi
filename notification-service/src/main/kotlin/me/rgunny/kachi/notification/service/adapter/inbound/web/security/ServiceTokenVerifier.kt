package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import java.security.MessageDigest
import java.util.HexFormat

/**
 * 받은 서비스 토큰을 설정의 해시와 비교하는 타입.
 *
 * 해시는 토큰 문자열의 SHA-256을 16진수로 적은 값이다.
 */
class ServiceTokenVerifier(hashes: List<String>) {
    private val digests: List<ByteArray> = hashes.map(HexFormat.of()::parseHex)

    /** 설정에 해시가 있는 토큰인지 확인하는 함수. */
    fun matches(token: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())

        return digests.any { MessageDigest.isEqual(it, digest) }
    }
}
