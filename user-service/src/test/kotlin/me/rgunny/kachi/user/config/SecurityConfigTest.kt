package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.adapter.inbound.web.ChannelBindingController
import me.rgunny.kachi.user.adapter.inbound.web.InternalAdminAuthController
import me.rgunny.kachi.user.adapter.inbound.web.InternalAuthController
import me.rgunny.kachi.user.adapter.inbound.web.InternalChannelBindingController
import me.rgunny.kachi.user.adapter.inbound.web.InternalKeywordController
import me.rgunny.kachi.user.adapter.inbound.web.InternalSubscriptionController
import me.rgunny.kachi.user.adapter.inbound.web.InternalUserController
import me.rgunny.kachi.user.adapter.inbound.web.JwksController
import me.rgunny.kachi.user.adapter.inbound.web.SubscriptionController
import me.rgunny.kachi.user.adapter.inbound.web.UserController
import me.rgunny.kachi.user.adapter.inbound.web.fake.WebMvcFakeOAuth2Config
import me.rgunny.kachi.user.adapter.inbound.web.fake.WebMvcFakeUseCaseConfig
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceCaller
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenAuthenticationFilter
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenCallers
import me.rgunny.kachi.user.adapter.inbound.web.security.ServiceTokenRejectionHandler
import me.rgunny.kachi.user.adapter.inbound.web.security.UnauthenticatedEntryPoint
import me.rgunny.kachi.user.adapter.outbound.auth.JwtKeySet
import me.rgunny.kachi.user.adapter.outbound.auth.JwtTokenProvider
import me.rgunny.kachi.user.adapter.outbound.auth.TokenPublicKeyJwtAdapter
import me.rgunny.kachi.user.application.port.inbound.auth.AuthenticateAccessTokenUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.ListTokenPublicKeysUseCase
import me.rgunny.kachi.user.application.service.AccessTokenAuthenticationService
import me.rgunny.kachi.user.application.service.TokenPublicKeyQueryService
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.support.TestRsaKeys
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.web.util.UriComponentsBuilder
import org.springframework.web.util.UriUtils
import java.net.URI
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.util.HexFormat
import java.util.UUID
import kotlin.test.assertContains
import kotlin.test.assertEquals

@WebMvcTest(
    controllers = [
        UserController::class,
        SubscriptionController::class,
        ChannelBindingController::class,
        InternalAuthController::class,
        InternalAdminAuthController::class,
        InternalChannelBindingController::class,
        InternalKeywordController::class,
        InternalSubscriptionController::class,
        InternalUserController::class,
        JwksController::class
    ]
)
@AutoConfigureMockMvc
@ImportAutoConfiguration(
    SecurityAutoConfiguration::class,
    ServletWebSecurityAutoConfiguration::class,
    SecurityFilterAutoConfiguration::class
)
@Import(
    ApiVersionConfig::class,
    SecurityConfig::class,
    UnauthenticatedEntryPoint::class,
    ServiceTokenRejectionHandler::class,
    SecurityConfigTest.JwtTestConfig::class,
    WebMvcFakeOAuth2Config::class,
    WebMvcFakeUseCaseConfig::class
)
@DisplayName("SecurityConfig")
class SecurityConfigTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val jwtTokenProvider: JwtTokenProvider
) {

    @Nested
    @DisplayName("permit all")
    inner class PermitAll {

        @Test
        @DisplayName("OAuth2 인증 시작 endpoint는 인증 없이 provider로 리다이렉트한다")
        fun permitOAuth2AuthorizationApi() {
            mockMvc.get("/oauth2/authorization/google") {
                accept = MediaType.TEXT_HTML
            }.andExpect {
                status { is3xxRedirection() }
                header { exists("Location") }
                cookie { exists("__Host-Http-oauth2-request") }
            }
        }

        @Test
        @DisplayName("공개 키 API는 인증 없이 접근할 수 있다")
        fun permitJwksApi() {
            mockMvc.get("/.well-known/jwks.json").andExpect {
                status { isOk() }
            }
        }

        @Test
        @DisplayName("Prometheus scrape endpoint는 security chain이 인증 없이 통과시킨다")
        fun permitPrometheusEndpoint() {
            // slice에 actuator endpoint가 없어 404 (security chain이 막으면 401)
            mockMvc.get("/actuator/prometheus").andExpect {
                status { isNotFound() }
            }
        }

    }

    @Nested
    @DisplayName("authenticated")
    inner class Authenticated {

        @Test
        @DisplayName("내 정보 조회 API는 인증을 요구한다")
        fun requireAuthenticationForGetMeApi() {
            mockMvc.get("/api/v1/me") {
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isUnauthorized() }
                header { string("WWW-Authenticate", "Bearer") }
                content { string("""{"success":false,"data":null,"error":{"code":"ACCESS_TOKEN_REQUIRED","message":"로그인이 필요합니다"}}""") }
            }
        }

        @Test
        @DisplayName("내 정보 조회 API는 access token으로 접근할 수 있다")
        fun permitGetMeApiWithAccessToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.get("/api/v1/me") {
                header("Authorization", "Bearer ${token.value}")
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isOk() }
            }
        }

        @Test
        @DisplayName("내 정보 조회 API는 refresh token으로 접근할 수 없다")
        fun rejectGetMeApiWithRefreshToken() {
            val token = jwtTokenProvider.createRefreshToken(UserId.newId())

            mockMvc.get("/api/v1/me") {
                header("Authorization", "Bearer ${token.value}")
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @ParameterizedTest
        @ValueSource(strings = ["/api/v1/me", "/api/v1/me/keywords", "/api/v1/me/channel-bindings", "/api/1/me", "/api/v1.0/me"])
        @DisplayName("관리자의 access token으로는 내 정보 아래의 API에 접근할 수 없다")
        fun rejectMeApisWithAdminToken(path: String) {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.ADMIN)

            mockMvc.get(path) {
                header("Authorization", "Bearer ${token.value}")
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isForbidden() }
            }
        }

        @Test
        @DisplayName("관리자의 access token으로는 탈퇴할 수 없다")
        fun rejectWithdrawalWithAdminToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.ADMIN)

            mockMvc.delete("/api/v1/me") {
                header("Authorization", "Bearer ${token.value}")
            }.andExpect {
                status { isForbidden() }
            }
        }

        @Test
        @DisplayName("내 탈퇴 API는 인증을 요구한다")
        fun requireAuthenticationForDeactivateMeApi() {
            mockMvc.delete("/api/v1/me") {
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("내 탈퇴 API는 access token으로 접근할 수 있다")
        fun permitDeactivateMeApiWithAccessToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.delete("/api/v1/me") {
                header("Authorization", "Bearer ${token.value}")
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isOk() }
            }
        }

        @Test
        @DisplayName("인증 사용자 관심 키워드 등록 API는 인증을 요구한다")
        fun requireAuthenticationForRegisterMyKeywordApi() {
            mockMvc.post("/api/v1/me/keywords") {
                contentType = MediaType.APPLICATION_JSON
                content = registerSubscriptionBody()
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("인증 사용자 관심 키워드 등록 API는 access token으로 접근할 수 있다")
        fun permitRegisterMyKeywordApiWithAccessToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.post("/api/v1/me/keywords") {
                header("Authorization", "Bearer ${token.value}")
                contentType = MediaType.APPLICATION_JSON
                content = registerSubscriptionBody()
            }.andExpect {
                status { isCreated() }
            }
        }

        @Test
        @DisplayName("인증 사용자 관심 키워드 목록 조회 API는 인증을 요구한다")
        fun requireAuthenticationForListMyKeywordsApi() {
            mockMvc.get("/api/v1/me/keywords") {
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("인증 사용자 관심 키워드 목록 조회 API는 access token으로 접근할 수 있다")
        fun permitListMyKeywordsApiWithAccessToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.get("/api/v1/me/keywords") {
                header("Authorization", "Bearer ${token.value}")
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isOk() }
            }
        }

        @Test
        @DisplayName("관심 키워드 수정 API는 인증을 요구한다")
        fun requireAuthenticationForUpdateKeywordApi() {
            mockMvc.patch("/api/v1/me/keywords/${SubscriptionId.newId().value}") {
                contentType = MediaType.APPLICATION_JSON
                content = updateSubscriptionBody()
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("관심 키워드 수정 API는 access token으로 접근할 수 있다")
        fun permitUpdateKeywordApiWithAccessToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.patch("/api/v1/me/keywords/${SubscriptionId.newId().value}") {
                header("Authorization", "Bearer ${token.value}")
                contentType = MediaType.APPLICATION_JSON
                content = updateSubscriptionBody()
            }.andExpect {
                status { isOk() }
            }
        }

        @Test
        @DisplayName("관심 키워드 삭제 API는 인증을 요구한다")
        fun requireAuthenticationForDeleteKeywordApi() {
            mockMvc.delete("/api/v1/me/keywords/${SubscriptionId.newId().value}").andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("관심 키워드 삭제 API는 access token으로 접근할 수 있다")
        fun permitDeleteKeywordApiWithAccessToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.delete("/api/v1/me/keywords/${SubscriptionId.newId().value}") {
                header("Authorization", "Bearer ${token.value}")
            }.andExpect {
                status { isNoContent() }
            }
        }

        @Test
        @DisplayName("채널 바인딩 목록 API는 인증을 요구한다")
        fun requireAuthenticationForListChannelBindingsApi() {
            mockMvc.get("/api/v1/me/channel-bindings") {
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("채널 바인딩 등록 API는 인증을 요구한다")
        fun requireAuthenticationForBindChannelApi() {
            mockMvc.put("/api/v1/me/channel-bindings/SLACK") {
                contentType = MediaType.APPLICATION_JSON
                content = webhookBindingBody()
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("채널 바인딩 등록 API는 access token으로 접근할 수 있다")
        fun permitBindChannelApiWithAccessToken() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.put("/api/v1/me/channel-bindings/SLACK") {
                header("Authorization", "Bearer ${token.value}")
                contentType = MediaType.APPLICATION_JSON
                content = webhookBindingBody()
            }.andExpect {
                status { isOk() }
            }
        }

        @Test
        @DisplayName("Telegram 바인딩은 본문 없이 access token으로 접근할 수 있다")
        fun permitTelegramBindWithoutBody() {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            mockMvc.put("/api/v1/me/channel-bindings/TELEGRAM") {
                header("Authorization", "Bearer ${token.value}")
            }.andExpect {
                status { isOk() }
            }
        }

        @Test
        @DisplayName("채널 바인딩 해지 API는 인증을 요구한다")
        fun requireAuthenticationForRevokeChannelBindingApi() {
            mockMvc.delete("/api/v1/me/channel-bindings/SLACK").andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("허용하지 않은 API는 인증을 요구한다")
        fun requireAuthenticationForOtherApis() {
            mockMvc.get("/api/v1/unknown") {
                accept = MediaType.APPLICATION_JSON
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        @Test
        @DisplayName("공개하지 않은 actuator endpoint는 인증을 요구한다")
        fun requireAuthenticationForEnvEndpoint() {
            mockMvc.get("/actuator/env").andExpect {
                status { isUnauthorized() }
            }
        }
    }

    @Nested
    @DisplayName("internal API")
    inner class InternalApi {

        @ParameterizedTest
        @EnumSource(ServiceCaller::class)
        @DisplayName("서비스 토큰의 호출자는 자기에게 허락된 API만 부를 수 있다")
        fun permitOnlyAllowedApis(caller: ServiceCaller) {
            val permitted = INTERNAL_APIS.keys.filter { api ->
                internalRequest(api) { header(ServiceTokenAuthenticationFilter.HEADER, caller.name) } != HttpStatus.FORBIDDEN.value()
            }

            assertEquals(INTERNAL_APIS.filterValues { caller in it }.keys.toList(), permitted)
        }

        @Test
        @DisplayName("서비스 토큰이 없거나 모르는 값이면 401이다")
        fun rejectMissingOrUnknownToken() {
            INTERNAL_APIS.keys.forEach { api ->
                assertEquals(HttpStatus.UNAUTHORIZED.value(), internalRequest(api) {}, "$api")
                assertEquals(
                    HttpStatus.UNAUTHORIZED.value(),
                    internalRequest(api) { header(ServiceTokenAuthenticationFilter.HEADER, "unknown-token") },
                    "$api"
                )
            }
        }

        @Test
        @DisplayName("거부한 응답은 공통 오류 본문으로 사유를 싣는다")
        fun respondErrorCode() {
            val withoutToken = mockMvc.get(USERS).andReturn().response
            val byAnotherCaller = mockMvc.get(USERS) {
                header(ServiceTokenAuthenticationFilter.HEADER, ServiceCaller.AI.name)
            }.andReturn().response

            assertContains(withoutToken.contentAsString, "\"code\":\"SERVICE_TOKEN_REQUIRED\"")
            assertContains(byAnotherCaller.contentAsString, "\"code\":\"SERVICE_CALLER_NOT_ALLOWED\"")
        }

        @ParameterizedTest
        @EnumSource(TokenRole::class)
        @DisplayName("로그인 토큰만으로는 401이다")
        fun rejectLoginToken(role: TokenRole) {
            val token = jwtTokenProvider.createAccessToken(UserId.newId(), role)

            INTERNAL_APIS.keys.forEach { api ->
                val status = internalRequest(api) { header("Authorization", "Bearer ${token.value}") }

                assertEquals(HttpStatus.UNAUTHORIZED.value(), status, "$api")
            }
        }

        @ParameterizedTest
        @ValueSource(strings = ["1", "v1.0", "v01", "v2", "%761"])
        @DisplayName("버전을 다르게 적은 경로도 로그인 토큰으로는 401, 허락되지 않은 호출자의 토큰으로는 403이다")
        fun rejectOtherVersionNotation(version: String) {
            val uri = URI("/api/$version/internal/users/${UUID.randomUUID()}/channel-bindings/SLACK")
            val loginToken = jwtTokenProvider.createAccessToken(UserId.newId(), TokenRole.ADMIN)

            val byLogin = mockMvc.perform(get(uri).header("Authorization", "Bearer ${loginToken.value}")).andReturn()
            val byAnotherCaller = mockMvc.perform(get(uri).header(ServiceTokenAuthenticationFilter.HEADER, ServiceCaller.AI.name)).andReturn()

            assertEquals(HttpStatus.UNAUTHORIZED.value(), byLogin.response.status)
            assertEquals(HttpStatus.FORBIDDEN.value(), byAnotherCaller.response.status)
        }

        @Test
        @DisplayName("규칙이 없는 internal 경로는 서비스 토큰으로도 부를 수 없다")
        fun rejectUnlistedApi() {
            ServiceCaller.entries.forEach { caller ->
                val status = internalRequest(HttpMethod.GET to "/api/v1/internal/unknown") {
                    header(ServiceTokenAuthenticationFilter.HEADER, caller.name)
                }

                assertEquals(HttpStatus.FORBIDDEN.value(), status, "$caller")
            }
        }

        @Test
        @DisplayName("서비스 토큰으로는 사용자 API를 부를 수 없다")
        fun rejectUserApiWithServiceToken() {
            mockMvc.get("/api/v1/me") {
                header(ServiceTokenAuthenticationFilter.HEADER, ServiceCaller.WORKER.name)
            }.andExpect {
                status { isUnauthorized() }
            }
        }

        private fun internalRequest(api: Pair<HttpMethod, String>, customize: MockHttpServletRequestBuilder.() -> Unit): Int {
            val (method, path) = api
            val request = request(method, path).contentType(MediaType.APPLICATION_JSON).content(INTERNAL_BODIES[path].orEmpty())

            return mockMvc.perform(request.apply(customize)).andReturn().response.status
        }
    }

    @Nested
    @DisplayName("소셜 로그인 실패")
    inner class OAuth2LoginFailure {

        @Test
        @DisplayName("provider의 화면에서 취소하면 취소 사유와 함께 화면으로 돌아간다")
        fun redirectWhenCancelled() {
            val authorization = mockMvc.get("/oauth2/authorization/google").andReturn().response
            val state = UriComponentsBuilder.fromUriString(authorization.redirectedUrl!!)
                .build(true)
                .queryParams
                .getFirst("state")!!

            mockMvc.get("/login/oauth2/code/google") {
                cookie(*authorization.cookies)
                param("error", "access_denied")
                param("state", UriUtils.decode(state, Charsets.UTF_8))
            }.andExpect {
                redirectedUrl("http://localhost:8088/login/callback?error=cancelled")
            }
        }

        @Test
        @DisplayName("로그인을 시작한 쿠키가 없으면 실패 사유와 함께 화면으로 돌아간다")
        fun redirectWithoutAuthorizationRequest() {
            mockMvc.get("/login/oauth2/code/google") {
                param("code", "code")
                param("state", "state")
            }.andExpect {
                redirectedUrl("http://localhost:8088/login/callback?error=login_failed")
            }
        }
    }

    private fun registerSubscriptionBody(): String {
        return """
            {
              "name": "Trump",
              "channels": ["SLACK"]
            }
        """.trimIndent()
    }

    private fun updateSubscriptionBody(): String {
        return """
            {
              "enabled": true
            }
        """.trimIndent()
    }

    private fun webhookBindingBody(): String {
        return """
            {
              "webhookUrl": "https://hooks.slack.com/services/T000/B000/XXXX"
            }
        """.trimIndent()
    }

    private companion object {
        const val USERS = "/api/v1/internal/users?role=ADMIN"
        const val RECIPIENTS_SEARCH = "/api/v1/internal/subscriptions/recipients/search"
        const val TELEGRAM_LINK = "/api/v1/internal/channel-bindings/telegram/link"
        const val LOGIN_CODE_EXCHANGE = "/api/v1/internal/auth/login-codes/exchange"
        const val TOKEN_REFRESH = "/api/v1/internal/auth/token/refresh"
        const val LOGOUT = "/api/v1/internal/auth/logout"
        const val ADMIN_LOGIN = "/api/v1/internal/auth/admin/login"
        const val ADMIN_TOKEN_REFRESH = "/api/v1/internal/auth/admin/token/refresh"
        const val ADMIN_LOGOUT = "/api/v1/internal/auth/admin/logout"

        /** internal API와 그 API를 부를 수 있는 호출자. */
        val INTERNAL_APIS = mapOf(
            (HttpMethod.GET to "/api/v1/internal/keywords/active") to setOf(ServiceCaller.COLLECTOR, ServiceCaller.AI),
            (HttpMethod.POST to RECIPIENTS_SEARCH) to setOf(ServiceCaller.ROUTING),
            (HttpMethod.GET to USERS) to setOf(ServiceCaller.ROUTING),
            (HttpMethod.GET to "/api/v1/internal/users/${UUID.randomUUID()}/channel-bindings/SLACK") to setOf(ServiceCaller.WORKER),
            (HttpMethod.POST to TELEGRAM_LINK) to setOf(ServiceCaller.TELEGRAM_BINDING),
            (HttpMethod.POST to LOGIN_CODE_EXCHANGE) to setOf(ServiceCaller.GATEWAY),
            (HttpMethod.POST to TOKEN_REFRESH) to setOf(ServiceCaller.GATEWAY),
            (HttpMethod.POST to LOGOUT) to setOf(ServiceCaller.GATEWAY),
            (HttpMethod.POST to ADMIN_LOGIN) to setOf(ServiceCaller.GATEWAY),
            (HttpMethod.POST to ADMIN_TOKEN_REFRESH) to setOf(ServiceCaller.GATEWAY),
            (HttpMethod.POST to ADMIN_LOGOUT) to setOf(ServiceCaller.GATEWAY)
        )
        val INTERNAL_BODIES = mapOf(
            RECIPIENTS_SEARCH to """{"keywords": ["tesla"], "cursor": null}""",
            TELEGRAM_LINK to """{"token": "token", "chatId": "123456789"}""",
            LOGIN_CODE_EXCHANGE to """{"code": "login-code", "browserKey": "browser-key"}""",
            TOKEN_REFRESH to """{"refreshToken": "refresh-token"}""",
            LOGOUT to """{"refreshToken": "refresh-token"}""",
            ADMIN_LOGIN to """{"loginId": "kachi-ops", "password": "correct-admin-password"}""",
            ADMIN_TOKEN_REFRESH to """{"refreshToken": "refresh-token"}""",
            ADMIN_LOGOUT to """{"refreshToken": "refresh-token"}"""
        )
    }

    @TestConfiguration(proxyBeanMethods = false)
    class JwtTestConfig {

        /** 호출자의 이름을 토큰으로 받는 호출자 목록을 만드는 함수. */
        @Bean
        fun serviceTokenCallers(): ServiceTokenCallers {
            return ServiceTokenCallers(
                ServiceCaller.entries.associateWith { caller ->
                    listOf(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(caller.name.toByteArray())))
                }
            )
        }

        @Bean
        fun jwtKeySet(): JwtKeySet = JwtKeySet(TestRsaKeys.privateKeyOf(TestRsaKeys.newKeyPair()))

        @Bean
        fun listTokenPublicKeysUseCase(jwtKeySet: JwtKeySet): ListTokenPublicKeysUseCase {
            return TokenPublicKeyQueryService(TokenPublicKeyJwtAdapter(jwtKeySet))
        }

        @Bean
        fun jwtTokenProvider(jwtKeySet: JwtKeySet): JwtTokenProvider {
            // SecurityConfig slice test는 properties binding 대신 필터에 필요한 provider만 직접 제공한다.
            return JwtTokenProvider(
                keys = jwtKeySet,
                accessTokenTtl = Duration.ofMinutes(15),
                refreshTokenTtl = Duration.ofDays(14),
                clock = Clock.systemUTC()
            )
        }

        @Bean
        fun authenticateAccessTokenUseCase(jwtTokenProvider: JwtTokenProvider): AuthenticateAccessTokenUseCase {
            return AccessTokenAuthenticationService(jwtTokenProvider)
        }
    }
}
