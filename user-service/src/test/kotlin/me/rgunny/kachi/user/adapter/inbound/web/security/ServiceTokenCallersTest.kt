package me.rgunny.kachi.user.adapter.inbound.web.security

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ServiceTokenCallers")
class ServiceTokenCallersTest {

    // `printf %s <토큰> | openssl dgst -sha256`의 출력
    private val callers = ServiceTokenCallers(
        mapOf(
            ServiceCaller.COLLECTOR to listOf("2a118f0dbc5effb7ddb08a713fb8410ae265d39a3c7b87319d59dab5b12ed011", "348893D9EFD815448CF383126CFA0DB75CDE8027D56DFB50A6EE367FA9596405"),
            ServiceCaller.TELEGRAM_BINDING to emptyList()
        )
    )

    @Test
    @DisplayName("새 토큰과 옛 토큰을 모두 같은 호출자로 찾는다")
    fun findCallerByEveryToken() {
        assertEquals(ServiceCaller.COLLECTOR, callers.find("collector-token"))
        assertEquals(ServiceCaller.COLLECTOR, callers.find("old-collector-token"))
    }

    @Test
    @DisplayName("모르는 토큰, 빈 토큰, 해시 자체는 호출자가 없다")
    fun findNoCaller() {
        listOf("unknown-token", "", "2a118f0dbc5effb7ddb08a713fb8410ae265d39a3c7b87319d59dab5b12ed011").forEach { token ->
            assertNull(callers.find(token))
        }
    }
}
