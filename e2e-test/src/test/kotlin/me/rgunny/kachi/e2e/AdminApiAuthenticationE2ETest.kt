package me.rgunny.kachi.e2e

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

@DisplayName("운영 API의 관리자 인증 e2e")
class AdminApiAuthenticationE2ETest : KachiCycleE2ETestBase() {

    @Test
    @DisplayName("운영 API는 토큰이 없으면 401, 관리자가 아니면 403, 로그인한 관리자면 200이다")
    fun requireAdminToken() {
        val adminToken = users.loginAdmin(cluster.adminPassword)
        val userToken = users.registerUser("admin-api").accessToken

        adminApis().forEach { url ->
            assertEquals(401, http.get(url).status, url)
            assertEquals(403, http.get(url, bearer = userToken).status, url)
            assertEquals(200, http.get(url, bearer = adminToken).status, url)
        }
    }

    private fun adminApis(): List<String> = listOf(
        "${cluster.collector.baseUrl}/api/v1/admin/collector/outboxes",
        "${cluster.storyService.baseUrl}/api/v1/admin/stories",
        "${cluster.aiService.baseUrl}/api/v1/admin/ai/outboxes"
    )
}
