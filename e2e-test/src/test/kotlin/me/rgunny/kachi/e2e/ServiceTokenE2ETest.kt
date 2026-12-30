package me.rgunny.kachi.e2e

import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals

class ServiceTokenE2ETest : KachiCycleE2ETestBase() {

    @Test
    fun `수신 주소는 worker의 토큰으로만 조회된다`() {
        val user = users.registerUser("service-token")
        users.bindSlack(user, UUID.randomUUID().toString())
        val url = "${cluster.userService.baseUrl}/api/v1/internal/users/${user.userId}/channel-bindings/SLACK"

        assertEquals(401, http.get(url).status, "토큰 없음")
        assertEquals(401, http.get(url, serviceToken = "unknown-token").status, "모르는 토큰")
        assertEquals(401, http.get(url, bearer = user.accessToken).status, "로그인 토큰")
        assertEquals(403, http.get(url, serviceToken = cluster.serviceTokens.collector).status, "허락되지 않은 서비스")
        assertEquals(200, http.get(url, serviceToken = cluster.serviceTokens.worker).status, "worker")
    }
}
