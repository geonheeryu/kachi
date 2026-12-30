package me.rgunny.kachi.ai.adapter.inbound.web

import java.time.DateTimeException
import java.time.Instant
import java.util.Base64
import java.util.UUID
import org.springframework.web.server.ServerWebInputException

/**
 * 시각의 내림차순으로 나눈 목록에서 마지막으로 읽은 행의 위치.
 */
data class PageCursor(
    val at: Instant,
    val id: UUID
) {

    /**
     * 다음 페이지를 읽을 위치를 주소에 싣는 문자열로 바꾸는 함수.
     */
    fun encode(): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString("$at$SEPARATOR$id".toByteArray())
    }

    companion object {
        private const val SEPARATOR = '|'

        /**
         * 주소로 받은 문자열을 위치로 읽고, 읽을 수 없으면 [ServerWebInputException]을 던지는 함수.
         */
        fun decode(value: String): PageCursor {
            return try {
                val (at, id) = String(Base64.getUrlDecoder().decode(value)).split(SEPARATOR, limit = 2)

                PageCursor(
                    // MongoDB의 날짜로 바꿀 수 없는 시각이면 ArithmeticException
                    at = Instant.parse(at).also { it.toEpochMilli() },
                    id = UUID.fromString(id)
                )
            } catch (exception: DateTimeException) {
                throw invalid(exception)
            } catch (exception: ArithmeticException) {
                throw invalid(exception)
            } catch (exception: IllegalArgumentException) {
                throw invalid(exception)
            } catch (exception: IndexOutOfBoundsException) {
                throw invalid(exception)
            }
        }

        private fun invalid(cause: RuntimeException): ServerWebInputException {
            return ServerWebInputException("cursor가 올바르지 않습니다", null, cause)
        }
    }
}
