package me.rgunny.kachi.notification.routing.application.service

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("SubscriberCursor")
class SubscriberCursorTest {
    @Test
    @DisplayName("묶음 번호와 페이지 커서를 콜론으로 잇고, 묶음의 첫 페이지면 콜론 뒤를 비운다")
    fun encode() {
        assertEquals("0:user-2", SubscriberCursor(batch = 0, pageCursor = "user-2").encode())
        assertEquals("1:", SubscriberCursor(batch = 1, pageCursor = null).encode())
    }

    @ParameterizedTest
    @ValueSource(strings = ["0:user-2", "1:", "12:user:2"])
    @DisplayName("문자열로 바꾼 커서를 그대로 되돌린다")
    fun decode(value: String) {
        assertEquals(value, SubscriberCursor.decode(value).encode())
    }

    @ParameterizedTest
    @ValueSource(strings = ["user-2", ":user-2", "x:user-2", "-1:user-2", "0: "])
    @DisplayName("묶음 번호가 없거나 음수이거나 페이지 커서가 공백이면 거부한다")
    fun rejectInvalid(value: String) {
        assertFailsWith<IllegalArgumentException> { SubscriberCursor.decode(value) }
    }
}
