package me.rgunny.kachi.user.adapter.inbound.web

import me.rgunny.kachi.user.adapter.inbound.web.dto.RecipientRole
import me.rgunny.kachi.user.adapter.inbound.web.fake.FakeFindAdminChannelsUseCase
import me.rgunny.kachi.user.domain.SubscriptionChannel
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import kotlin.test.assertEquals

@DisplayName("InternalUserController")
class InternalUserControllerTest {
    private val findAdminChannelsUseCase = FakeFindAdminChannelsUseCase()
    private val controller = InternalUserController(findAdminChannelsUseCase)

    @Test
    @DisplayName("관리자의 id 문자열과 정렬한 채널 목록을 돌려준다")
    fun mapAdminChannels() {
        val response = controller.findUsersByRole(RecipientRole.ADMIN)

        assertEquals(HttpStatus.OK, response.statusCode)
        val body = response.body?.data?.single()
        assertEquals(findAdminChannelsUseCase.result?.userId?.value?.toString(), body?.userId)
        assertEquals(listOf(SubscriptionChannel.SLACK, SubscriptionChannel.TELEGRAM), body?.channels)
    }

    @Test
    @DisplayName("알림을 받을 관리자가 없으면 빈 목록이다")
    fun emptyWithoutAdmin() {
        findAdminChannelsUseCase.result = null

        val response = controller.findUsersByRole(RecipientRole.ADMIN)

        assertEquals(emptyList(), response.body?.data)
    }
}
