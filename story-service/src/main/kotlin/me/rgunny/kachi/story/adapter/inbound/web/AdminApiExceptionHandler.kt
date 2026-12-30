package me.rgunny.kachi.story.adapter.inbound.web

import me.rgunny.kachi.story.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.story.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.story.application.exception.StoryErrorCode
import me.rgunny.kachi.story.application.exception.StoryException
import me.rgunny.kachi.story.application.exception.StoryOperationErrorCode
import me.rgunny.kachi.story.application.exception.StoryOutboxErrorCode
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.server.ServerWebInputException

/**
 * 운영 API가 던진 예외를 `ApiResponse` 오류 응답으로 옮기는 예외 핸들러.
 *
 * application 예외는 전부 [StoryException]이고 [StoryErrorCode]를 가지므로 타입이 아니라 코드로 분기한다.
 * HTTP status는 application이 아니라 web [ErrorCode]가 갖는다.
 */
@RestControllerAdvice
class AdminApiExceptionHandler {

    @ExceptionHandler(StoryException::class)
    fun handleStoryException(exception: StoryException): ResponseEntity<ApiResponse<Unit>> {
        val errorCode = ERROR_CODES[exception.errorCode]

        // 응답 코드를 정하지 않은 실패
        if (errorCode == null) {
            log.error("Unmapped admin API failure: code={}", exception.errorCode.code, exception)
            return failure(ErrorCode.INTERNAL_ERROR, message = null)
        }

        return failure(errorCode, exception.message)
    }

    /**
     * 타입이 맞지 않는 파라미터의 오류를 `ApiResponse` 오류 응답으로 옮기는 함수.
     *
     * 여기서 잡지 않으면 WebFlux가 자체 형식의 body로 응답한다.
     */
    @ExceptionHandler(ServerWebInputException::class)
    fun handleInvalidInput(exception: ServerWebInputException): ResponseEntity<ApiResponse<Unit>> {
        return failure(ErrorCode.INVALID_REQUEST, exception.reason)
    }

    private fun failure(errorCode: ErrorCode, message: String?): ResponseEntity<ApiResponse<Unit>> {
        return ResponseEntity.status(errorCode.status)
            .body(ApiResponse.failure(errorCode, message))
    }

    private companion object {
        val log = LoggerFactory.getLogger(AdminApiExceptionHandler::class.java)

        val ERROR_CODES: Map<StoryErrorCode, ErrorCode> = mapOf(
            StoryOperationErrorCode.STORY_NOT_FOUND to ErrorCode.STORY_NOT_FOUND,
            StoryOperationErrorCode.STORY_NOT_OPEN to ErrorCode.STORY_NOT_OPEN,
            StoryOperationErrorCode.MERGE_INCOMPATIBLE to ErrorCode.STORY_MERGE_INCOMPATIBLE,
            StoryOperationErrorCode.SPLIT_ARTICLES_REQUIRED to ErrorCode.INVALID_STORY_SPLIT,
            StoryOperationErrorCode.SPLIT_ARTICLES_NOT_IN_STORY to ErrorCode.INVALID_STORY_SPLIT,
            StoryOperationErrorCode.SPLIT_ALL_ARTICLES_REJECTED to ErrorCode.INVALID_STORY_SPLIT,
            StoryOperationErrorCode.REORGANIZE_CONFLICT to ErrorCode.STORY_CHANGED,
            StoryOutboxErrorCode.OUTBOX_NOT_FOUND to ErrorCode.OUTBOX_NOT_FOUND,
            StoryOutboxErrorCode.OUTBOX_NOT_RECOVERABLE to ErrorCode.OUTBOX_NOT_RECOVERABLE
        )
    }
}
