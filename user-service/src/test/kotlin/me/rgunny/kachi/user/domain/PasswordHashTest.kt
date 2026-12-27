package me.rgunny.kachi.user.domain

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertFailsWith

@DisplayName("PasswordHash")
class PasswordHashTest {

    @ParameterizedTest
    @ValueSource(strings = ["", "plain-password", "{bcrypt}", "{}hash", "{bcrypt}with space"])
    @DisplayName("알고리즘의 이름과 해시가 이어진 값만 받는다")
    fun rejectValueWithoutAlgorithm(value: String) {
        assertFailsWith<IllegalArgumentException> { PasswordHash.of(value) }
    }
}
