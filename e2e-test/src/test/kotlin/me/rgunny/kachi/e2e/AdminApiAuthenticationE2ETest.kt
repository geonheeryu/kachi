package me.rgunny.kachi.e2e

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

@DisplayName("운영 API와 접수 API의 인증 e2e")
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

    @Test
    @DisplayName("접수 API는 전용 서비스 토큰이 없으면 관리자와 다른 서비스도 401이다")
    fun requireServiceToken() {
        val url = "${cluster.notificationService.baseUrl}/api/v1/notifications"
        val adminToken = users.loginAdmin(cluster.adminPassword)

        val responses = listOf(
            http.post(url),
            http.post(url, bearer = adminToken),
            http.post(url, serviceToken = cluster.serviceTokens.routing)
        )

        responses.forEach { assertEquals("SERVICE_TOKEN_REQUIRED", it.expect(401).json.path("error").path("code").asString()) }
    }

    private fun adminApis(): List<String> = listOf(
        "${cluster.collector.baseUrl}/api/v1/admin/collector/outboxes",
        "${cluster.storyService.baseUrl}/api/v1/admin/stories",
        "${cluster.aiService.baseUrl}/api/v1/admin/ai/outboxes",
        "${cluster.notificationService.baseUrl}/api/v1/admin/notifications?requestId=unknown"
    )
}
