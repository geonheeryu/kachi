package me.rgunny.kachi.user.application.port.outbound.binding

/**
 * 채널 주소 암복호화 출력 포트([keyVersion]은 암호문을 만든 키의 번호).
 *
 * 같은 평문을 두 번 암호화해도 결과가 달라야 한다.
 */
interface AddressCipherPort {
    val keyVersion: Int

    fun encrypt(plaintext: String): ByteArray

    fun decrypt(ciphertext: ByteArray): String
}
