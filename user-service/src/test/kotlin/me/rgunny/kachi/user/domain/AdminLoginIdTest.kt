package me.rgunny.kachi.user.domain

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("AdminLoginId")
class AdminLoginIdTest {

    @Test
    @DisplayName("로그인 아이디는 앞뒤 공백을 제거하고 소문자로 정규화한다")
    fun normalize() {
        assertEquals("kachi-ops_1.a", AdminLoginId.of("  Kachi-OPS_1.a ").value)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "kachi ops", "admin@kachi.test", "관리자", "ádmin", "\u212Aachi"])
    @DisplayName("로그인 아이디는 빈 값이나 허용하지 않은 문자를 가질 수 없다")
    fun rejectInvalidCharacters(value: String) {
        assertFailsWith<IllegalArgumentException> { AdminLoginId.of(value) }
    }

    @Test
    @DisplayName("로그인 아이디는 50자를 초과할 수 없다")
    fun rejectTooLong() {
        assertEquals(50, AdminLoginId.of("a".repeat(50)).value.length)
        assertFailsWith<IllegalArgumentException> { AdminLoginId.of("a".repeat(51)) }
    }
}
