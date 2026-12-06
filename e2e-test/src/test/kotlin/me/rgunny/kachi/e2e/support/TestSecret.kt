package me.rgunny.kachi.e2e.support

import java.security.SecureRandom
import java.util.Base64

/** 테스트 JVM이 기동마다 새로 만드는 credential·비밀 값의 생성기. */
object TestSecret {
    private val random = SecureRandom()

    /** base64로 표기한 32바이트 무작위 값. */
    fun generate(): String {
        val bytes = ByteArray(32).also { random.nextBytes(it) }
        return Base64.getEncoder().encodeToString(bytes)
    }
}
