package me.rgunny.kachi.user.adapter.inbound.web.oauth

import me.rgunny.kachi.user.adapter.inbound.web.exception.OAuth2LoginRejectedException
import me.rgunny.kachi.user.application.exception.DuplicateEmailException
import me.rgunny.kachi.user.application.exception.UnverifiedEmailException
import me.rgunny.kachi.user.application.port.inbound.auth.model.ResolveOAuthUserCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.ResolveOAuthUserResult
import me.rgunny.kachi.user.application.port.inbound.auth.ResolveOAuthUserUseCase
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.UserId
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.security.authentication.InternalAuthenticationServiceException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("OAuth2UserResolver")
class OAuth2UserResolverTest {

    @Test
    @DisplayName("OAuth2 attributes를 내부 인증 사용자로 변환한다")
    fun resolveOAuth2User() {
        val userId = UserId.newId()
        val useCase = FakeResolveOAuthUserUseCase(userId)
        val resolver = OAuth2UserResolver(useCase)
        val attributes = mapOf(
            "sub" to "google-123",
            "email" to "rgunny@kachi.com",
            "email_verified" to true,
            "name" to "rgunny"
        )

        val authenticatedUser = resolver.resolve("google", attributes)

        assertEquals(userId, authenticatedUser.userId)
        assertEquals(userId.value.toString(), authenticatedUser.name)
        assertEquals(attributes, authenticatedUser.attributes)
        assertEquals(AuthProvider.GOOGLE, useCase.command?.authProvider)
        assertEquals("google-123", useCase.command?.providerUserId)
        assertEquals("rgunny@kachi.com", useCase.command?.email)
        assertEquals(true, useCase.command?.emailVerified)
        assertEquals("rgunny", useCase.command?.nickname)
    }

    @Test
    @DisplayName("이미 쓰는 이메일로 가입하면 그 사유로 로그인을 거부한다")
    fun rejectDuplicateEmail() {
        val resolver = OAuth2UserResolver(
            FakeResolveOAuthUserUseCase(failure = DuplicateEmailException(Email.of("rgunny@kachi.com")))
        )

        val exception = assertFailsWith<OAuth2LoginRejectedException> {
            resolver.resolve("google", mapOf("sub" to "google-123", "email" to "rgunny@kachi.com"))
        }

        assertEquals(OAuth2LoginFailureReason.EMAIL_IN_USE, exception.reason)
    }

    @Test
    @DisplayName("provider가 확인하지 않은 이메일로 가입하면 그 사유로 로그인을 거부한다")
    fun rejectUnverifiedEmail() {
        val resolver = OAuth2UserResolver(
            FakeResolveOAuthUserUseCase(failure = UnverifiedEmailException(AuthProvider.GOOGLE))
        )

        val exception = assertFailsWith<OAuth2LoginRejectedException> {
            resolver.resolve("google", mapOf("sub" to "google-123", "email" to "rgunny@kachi.com"))
        }

        assertEquals(OAuth2LoginFailureReason.EMAIL_UNVERIFIED, exception.reason)
    }

    @Test
    @DisplayName("provider가 이메일을 주지 않으면 로그인 실패로 처리한다")
    fun failWithoutEmail() {
        val resolver = OAuth2UserResolver(FakeResolveOAuthUserUseCase())

        assertFailsWith<InternalAuthenticationServiceException> {
            resolver.resolve("google", mapOf("sub" to "google-123"))
        }
    }

    private class FakeResolveOAuthUserUseCase(
        private val userId: UserId = UserId.newId(),
        private val failure: RuntimeException? = null
    ) : ResolveOAuthUserUseCase {
        var command: ResolveOAuthUserCommand? = null

        override fun resolve(command: ResolveOAuthUserCommand): ResolveOAuthUserResult {
            failure?.let { throw it }
            this.command = command

            return ResolveOAuthUserResult(userId)
        }
    }
}
