package me.rgunny.kachi.ai.support

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.net.InetAddress
import kotlin.test.assertTrue

class TestStubServerTest {
    @Test
    @DisplayName("loopback 주소로만 요청을 받는다")
    fun listensOnLoopbackOnly() {
        TestStubServer().use { server ->
            assertTrue(InetAddress.getByName(server.host).isLoopbackAddress, "연 주소: ${server.host}")
        }
    }
}
