package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.inbound.internal.model.UserChannelsResult
import me.rgunny.kachi.user.application.service.fake.FakeChannelBindingPersistencePort
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.ChannelBinding
import me.rgunny.kachi.user.domain.PasswordHash
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fake.FakeAdminPersistencePort
import me.rgunny.kachi.user.fixture.UserTestFixture
import me.rgunny.kachi.user.fixture.UserTestFixture.activeBinding
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@DisplayName("AdminChannelsQueryService")
class AdminChannelsQueryServiceTest {

    private val admin = Admin.create(AdminLoginId.of("kachi-ops"), PasswordHash.of("{bcrypt}hash"))

    @Test
    @DisplayName("관리자의 ACTIVE 바인딩 채널만 모은다")
    fun findActiveChannels() {
        val service = service(
            admin,
            activeBinding(admin.id, SubscriptionChannel.SLACK),
            activeBinding(admin.id, SubscriptionChannel.TELEGRAM),
            activeBinding(admin.id, SubscriptionChannel.DISCORD).revoke(UserTestFixture.NOW),
            activeBinding(UserId.newId(), SubscriptionChannel.DISCORD)
        )

        assertEquals(
            UserChannelsResult(admin.id, setOf(SubscriptionChannel.SLACK, SubscriptionChannel.TELEGRAM)),
            service.findAdminChannels()
        )
    }

    @Test
    @DisplayName("ACTIVE 바인딩이 없으면 null이다")
    fun nullWithoutActiveBinding() {
        val service = service(admin, activeBinding(admin.id, SubscriptionChannel.SLACK).revoke(UserTestFixture.NOW))

        assertNull(service.findAdminChannels())
    }

    @Test
    @DisplayName("관리자가 없으면 null이다")
    fun nullWithoutAdmin() {
        val service = service(admin = null, activeBinding(UserId.newId(), SubscriptionChannel.SLACK))

        assertNull(service.findAdminChannels())
    }

    private fun service(admin: Admin?, vararg bindings: ChannelBinding): AdminChannelsQueryService {
        return AdminChannelsQueryService(FakeAdminPersistencePort(admin), FakeChannelBindingPersistencePort(bindings.toList()))
    }
}
