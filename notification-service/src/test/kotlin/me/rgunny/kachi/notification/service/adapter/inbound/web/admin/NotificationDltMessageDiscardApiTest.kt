package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import kotlin.test.assertEquals
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.DiscardNotificationDltMessageCommand
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.notification.service.fake.RecordingNotificationDltMessageAdminUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.service.support.AdminApiTestBase
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus

@WebFluxTest(controllers = [NotificationDltMessageAdminController::class])
@Import(NotificationDltMessageDiscardApiTest.TestBeans::class)
@DisplayName("DLT 폐기 API")
class NotificationDltMessageDiscardApiTest : AdminApiTestBase() {

    @Autowired
    private lateinit var useCase: RecordingNotificationDltMessageAdminUseCase

    @BeforeEach
    fun resetUseCase() = useCase.discards.clear()

    @Test
    @DisplayName("DLT 폐기의 기록에 access token의 관리자를 남긴다")
    fun passAdminOfToken() {
        val data = post(ApiPaths.V1_ADMIN_NOTIFICATION_DLT_MESSAGE_DISCARD, useCase.messageId.id, """{"reason": "broker restored"}""", HttpStatus.OK).get("data")

        assertEquals("DISCARDED", data.get("status").asString())
        assertEquals(listOf(ADMIN_ID to DiscardNotificationDltMessageCommand(useCase.messageId, "broker restored")), useCase.discards)
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    @DisplayName("DLT 폐기의 사유가 없거나 500자를 넘으면 거부한다")
    fun rejectInvalidReason(body: String) {
        val error = post(ApiPaths.V1_ADMIN_NOTIFICATION_DLT_MESSAGE_DISCARD, useCase.messageId.id, body, HttpStatus.BAD_REQUEST).get("error")

        assertEquals(ErrorCode.INVALID_REQUEST.name, error.get("code").asString())
        assertEquals(emptyList(), useCase.discards)
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["kachi-ops"])
    @DisplayName("토큰의 sub가 UUID가 아니면 조작하지 않는다")
    fun rejectSubjectThatIsNotUuid(subject: String?) {
        post(ApiPaths.V1_ADMIN_NOTIFICATION_DLT_MESSAGE_DISCARD, useCase.messageId.id, """{"reason": "broker restored"}""", HttpStatus.BAD_REQUEST, adminToken(subject))

        assertEquals(emptyList(), useCase.discards)
    }

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        fun notificationDltMessageAdminUseCase() = RecordingNotificationDltMessageAdminUseCase()
    }

    private companion object {

        @JvmStatic
        fun invalidBodies() = listOf("{}", """{"reason": " "}""", """{"reason": "${"a".repeat(501)}"}""")
    }
}
