package me.rgunny.kachi.user.application.token

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("BrowserKeyHash")
class BrowserKeyHashTest {

    @Test
    @DisplayName("해시를 만든 난수만 맞다고 답한다")
    fun matchOnlyOriginalKey() {
        // RFC 7636 부록 B의 난수와 해시
        val hash = BrowserKeyHash.of("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")

        assertTrue(hash.matches("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        assertFalse(hash.matches("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXK"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "short", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw+cM", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM="])
    @DisplayName("SHA-256의 base64url 표기가 아니면 만들 수 없다")
    fun rejectInvalidFormat(value: String) {
        assertFailsWith<IllegalArgumentException> { BrowserKeyHash.of(value) }
    }
}
