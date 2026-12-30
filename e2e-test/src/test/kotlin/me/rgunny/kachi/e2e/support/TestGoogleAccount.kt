package me.rgunny.kachi.e2e.support

/**
 * [TestGoogleOAuthServer]에 로그인할 수 있는 계정.
 */
data class TestGoogleAccount(
    val id: String,
    val email: String,
    val name: String
)
