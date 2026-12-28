package me.rgunny.kachi.user.application.token

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("LoginCode")
class LoginCodeTest {

    @Test
    @DisplayName("32바이트 난수를 주소에 그대로 넣을 수 있는 글자로 나타낸다")
    fun issueUrlSafeCode() {
        assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(LoginCode.issue().value))
    }

    @Test
    @DisplayName("문자열로 바꿔도 코드가 드러나지 않는다")
    fun hideValue() {
        val code = LoginCode.issue()

        assertFalse(code.toString().contains(code.value))
    }
}
