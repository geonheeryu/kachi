package me.rgunny.kachi.user.domain

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

@DisplayName("PasswordHash")
class PasswordHashTest {

    @ParameterizedTest
    @ValueSource(strings = ["", "plain-password", "{bcrypt}", "{}hash", "{bcrypt}with space"])
    @DisplayName("알고리즘의 이름과 해시가 이어진 값만 받는다")
    fun rejectValueWithoutAlgorithm(value: String) {
        assertFailsWith<IllegalArgumentException> { PasswordHash.of(value) }
    }

    @Test
    @DisplayName("값이 같으면 같은 해시다")
    fun compareByValue() {
        assertEquals(PasswordHash.of("{bcrypt}first"), PasswordHash.of("{bcrypt}first"))
        assertNotEquals(PasswordHash.of("{bcrypt}first"), PasswordHash.of("{bcrypt}second"))
    }

    @Test
    @DisplayName("문자열로 바꿔도 값이 드러나지 않는다")
    fun hideValue() {
        assertFalse("secret" in PasswordHash.of("{bcrypt}secret").toString())
    }
}
