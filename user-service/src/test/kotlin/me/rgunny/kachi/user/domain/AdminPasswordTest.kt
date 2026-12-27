package me.rgunny.kachi.user.domain

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

@DisplayName("AdminPassword")
class AdminPasswordTest {

    @Test
    @DisplayName("15자부터 받는다")
    fun requireMinimumLength() {
        assertEquals("a".repeat(15), AdminPassword.of("a".repeat(15)).value)
        assertFailsWith<IllegalArgumentException> { AdminPassword.of("a".repeat(14)) }
    }

    @Test
    @DisplayName("UTF-8로 72바이트까지 받는다")
    fun limitBytes() {
        assertEquals("가".repeat(24), AdminPassword.of("가".repeat(24)).value)
        assertFailsWith<IllegalArgumentException> { AdminPassword.of("가".repeat(24) + "a") }
    }

    @Test
    @DisplayName("문자열로 바꿔도 값이 드러나지 않는다")
    fun hideValue() {
        val value = "correct horse battery"

        assertFalse(value in AdminPassword.of(value).toString())
        assertFalse("secret" in PasswordHash.of("{bcrypt}secret").toString())
    }
}
