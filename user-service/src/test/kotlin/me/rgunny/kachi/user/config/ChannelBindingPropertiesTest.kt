package me.rgunny.kachi.user.config

import java.time.Duration
import kotlin.test.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ChannelBindingProperties")
class ChannelBindingPropertiesTest {

    @Test
    @DisplayName("문자열로 바꿔도 암호화 키가 나오지 않는다")
    fun hideEncryptionKey() {
        val properties = ChannelBindingProperties(encryptionKey = ENCRYPTION_KEY, linkTokenTtl = Duration.ofMinutes(10))

        assertFalse(ENCRYPTION_KEY in properties.toString())
    }

    private companion object {
        const val ENCRYPTION_KEY = "binding-encryption-key"
    }
}
