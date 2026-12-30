package me.rgunny.kachi.user.adapter.inbound.web.dto

import kotlin.test.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AdminLoginRequest")
class AdminLoginRequestTest {

    @Test
    @DisplayName("문자열로 바꿔도 로그인 아이디와 비밀번호가 드러나지 않는다")
    fun hideLoginIdAndPassword() {
        val text = AdminLoginRequest(loginId = "kachi-ops", password = "correct-admin-password").toString()

        assertFalse("kachi-ops" in text)
        assertFalse("correct-admin-password" in text)
    }
}
