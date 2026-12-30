package me.rgunny.kachi.notification.service.config

import java.time.Duration
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("JwkSetProperties")
class JwkSetPropertiesTest {

    @Test
    @DisplayName("user-service의 주소가 비어 있으면 거부한다")
    fun rejectBlankUserServiceBaseUrl() {
        assertFailsWith<IllegalArgumentException> {
            JwkSetProperties(userServiceBaseUrl = " ", timeout = Duration.ofSeconds(3), cacheTtl = Duration.ofMinutes(5))
        }
    }
}
