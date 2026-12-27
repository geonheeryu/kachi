package me.rgunny.kachi.notification.service.adapter.inbound.web.exception

import me.rgunny.kachi.notification.domain.NotificationDltMessageId
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.exception.InvalidNotificationDltMessageStateException
import me.rgunny.kachi.notification.exception.NotificationDltMessageNotFoundException
import me.rgunny.kachi.notification.exception.NotificationOutboxNotFoundException
import me.rgunny.kachi.notification.exception.NotificationRequestInProgressException
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.core.MethodParameter
import org.springframework.web.reactive.resource.NoResourceFoundException
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@DisplayName("GlobalExceptionHandler")
class GlobalExceptionHandlerTest {

    private val handler = GlobalExceptionHandler()

    @Test
    @DisplayName("validation 예외를 field errors와 timestamp를 포함한 ApiResponse로 변환한다")
    fun handleValidation() {
        val bindingResult = BeanPropertyBindingResult(Any(), "notificationRequest")
        bindingResult.addError(FieldError("notificationRequest", "requestId", "requestId는 필수입니다"))
        bindingResult.addError(FieldError("notificationRequest", "recipientId", "recipientId는 필수입니다"))
        val exception = MethodArgumentNotValidException(methodParameter(), bindingResult)

        val response = handler.handleValidation(exception)

        assertEquals(ErrorCode.INVALID_REQUEST.status, response.statusCode)
        val body = assertNotNull(response.body)
        val error = assertNotNull(body.error)
        assertEquals(false, body.success)
        assertEquals(ErrorCode.INVALID_REQUEST.name, error.code)
        assertEquals(ErrorCode.INVALID_REQUEST.message, error.message)
        assertEquals(2, error.errors.size)
        assertEquals("requestId", error.errors[0].field)
        assertEquals("requestId는 필수입니다", error.errors[0].message)
        assertNotNull(error.timestamp)
    }

    @Test
    @DisplayName("없는 경로의 요청을 404로 변환한다")
    fun handleNoResourceFound() {
        val response = handler.handleNoResourceFound(
            NoResourceFoundException(URI.create("/actuator/metrics/process.uptime"), "actuator/metrics/process.uptime")
        )

        assertEquals(ErrorCode.NOT_FOUND.status, response.statusCode)
        val body = assertNotNull(response.body)
        val error = assertNotNull(body.error)
        assertEquals(false, body.success)
        assertEquals(ErrorCode.NOT_FOUND.name, error.code)
        assertEquals(ErrorCode.NOT_FOUND.message, error.message)
    }

    @Test
    @DisplayName("outbox not found 예외를 404로 변환한다")
    fun handleNotificationOutboxNotFound() {
        val response = handler.handleNotificationOutboxNotFound(
            NotificationOutboxNotFoundException(NotificationOutboxId.newId())
        )

        assertEquals(ErrorCode.NOT_FOUND.status, response.statusCode)
        val body = assertNotNull(response.body)
        val error = assertNotNull(body.error)
        assertEquals(false, body.success)
        assertEquals(ErrorCode.NOT_FOUND.name, error.code)
    }

    @Test
    @DisplayName("같은 요청을 처리하는 중이면 409로 변환한다")
    fun handleNotificationRequestInProgress() {
        val response = handler.handleNotificationRequestInProgress(
            NotificationRequestInProgressException("request-1")
        )

        assertEquals(ErrorCode.REQUEST_IN_PROGRESS.status, response.statusCode)
        val body = assertNotNull(response.body)
        val error = assertNotNull(body.error)
        assertEquals(false, body.success)
        assertEquals(ErrorCode.REQUEST_IN_PROGRESS.name, error.code)
    }

    @Test
    @DisplayName("DLT message not found 예외를 404로 변환한다")
    fun handleNotificationDltMessageNotFound() {
        val response = handler.handleNotificationDltMessageNotFound(
            NotificationDltMessageNotFoundException(
                NotificationDltMessageId.fromOriginalRecord("notification.dispatch", 0, 100)
            )
        )

        assertEquals(ErrorCode.NOT_FOUND.status, response.statusCode)
        val body = assertNotNull(response.body)
        val error = assertNotNull(body.error)
        assertEquals(false, body.success)
        assertEquals(ErrorCode.NOT_FOUND.name, error.code)
    }

    @Test
    @DisplayName("invalid DLT message state 예외를 domain invariant 오류로 변환한다")
    fun handleInvalidNotificationDltMessageState() {
        val response = handler.handleInvalidNotificationDltMessageState(
            InvalidNotificationDltMessageStateException(
                messageId = NotificationDltMessageId.fromOriginalRecord("notification.dispatch", 0, 100),
                currentStatus = NotificationDltMessageStatus.DISCARDED,
                message = "notification dlt message is not discardable",
            )
        )

        assertEquals(ErrorCode.DOMAIN_INVARIANT.status, response.statusCode)
        val body = assertNotNull(response.body)
        val error = assertNotNull(body.error)
        assertEquals(false, body.success)
        assertEquals(ErrorCode.DOMAIN_INVARIANT.name, error.code)
    }

    private fun methodParameter(): MethodParameter {
        val method = this::class.java.getDeclaredMethod("dummy", String::class.java)
        return MethodParameter(method, 0)
    }

    @Suppress("unused")
    private fun dummy(value: String) {
    }
}
