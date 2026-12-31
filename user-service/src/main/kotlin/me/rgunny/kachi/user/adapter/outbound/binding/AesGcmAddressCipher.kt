package me.rgunny.kachi.user.adapter.outbound.binding

import me.rgunny.kachi.user.application.port.outbound.binding.AddressCipherPort
import org.springframework.security.crypto.encrypt.AesBytesEncryptor
import org.springframework.security.crypto.keygen.KeyGenerators
import java.util.Base64
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM 주소 암호화.
 *
 * GCM은 같은 키로 IV를 재사용하면 안 되므로 암호화할 때마다 새로 뽑는다.
 */
class AesGcmAddressCipher(
    base64Key: String,
    override val keyVersion: Int = 1
) : AddressCipherPort {

    private val encryptor: AesBytesEncryptor

    init {
        val key = try {
            Base64.getDecoder().decode(base64Key)
        } catch (exception: IllegalArgumentException) {
            throw IllegalArgumentException("암호화 키는 base64 문자열이어야 합니다", exception)
        }

        require(key.size == KEY_BYTES) { "암호화 키는 ${KEY_BYTES}바이트여야 합니다" }

        encryptor = AesBytesEncryptor(
            SecretKeySpec(key, "AES"),
            // 암호화마다 새 IV를 만드는 생성기
            KeyGenerators.secureRandom(IV_BYTES),
            AesBytesEncryptor.CipherAlgorithm.GCM
        )
    }

    override fun encrypt(plaintext: String): ByteArray {
        return encryptor.encrypt(plaintext.toByteArray(Charsets.UTF_8))
    }

    override fun decrypt(ciphertext: ByteArray): String {
        return String(encryptor.decrypt(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val KEY_BYTES = 32
        private const val IV_BYTES = 12
    }
}
