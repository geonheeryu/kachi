package me.rgunny.kachi.user.adapter.inbound.web.oauth

import me.rgunny.kachi.user.adapter.inbound.web.exception.OAuth2LoginRejectedException
import me.rgunny.kachi.user.application.exception.DuplicateEmailException
import me.rgunny.kachi.user.application.exception.UnverifiedEmailException
import me.rgunny.kachi.user.application.port.inbound.auth.model.ResolveOAuthUserCommand
import me.rgunny.kachi.user.application.port.inbound.auth.ResolveOAuthUserUseCase
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.stereotype.Component

/**
 * Spring Security가 조회한 OAuth2 attributes를 내부 인증 사용자로 변환하는 component.
 */
@Component
class OAuth2UserResolver(
    private val resolveOAuthUserUseCase: ResolveOAuthUserUseCase
) {

    /**
     * provider의 응답으로 내부 사용자를 찾거나 등록하는 함수.
     */
    fun resolve(registrationId: String, attributes: Map<String, Any>): OAuth2AuthenticatedUser {
        return try {
            resolveUser(registrationId, attributes)
        } catch (exception: DuplicateEmailException) {
            throw OAuth2LoginRejectedException(OAuth2LoginFailureReason.EMAIL_IN_USE, exception)
        } catch (exception: UnverifiedEmailException) {
            throw OAuth2LoginRejectedException(OAuth2LoginFailureReason.EMAIL_UNVERIFIED, exception)
        } catch (exception: RuntimeException) {
            throw InternalAuthenticationServiceException("소셜 로그인 사용자를 처리하지 못했습니다", exception)
        }
    }

    private fun resolveUser(registrationId: String, attributes: Map<String, Any>): OAuth2AuthenticatedUser {
        val userInfo = OAuth2UserInfoFactory.create(registrationId, attributes)
        val result = resolveOAuthUserUseCase.resolve(
            ResolveOAuthUserCommand(
                authProvider = OAuth2UserInfoFactory.authProvider(registrationId),
                providerUserId = userInfo.providerId,
                email = userInfo.email,
                emailVerified = userInfo.emailVerified,
                nickname = userInfo.nickname
            )
        )

        return OAuth2AuthenticatedUser(
            userId = result.userId,
            attributes = attributes
        )
    }
}
