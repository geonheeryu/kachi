package me.rgunny.kachi.user.adapter.inbound.web.oauth

import jakarta.servlet.http.Cookie
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import me.rgunny.kachi.user.support.DeserializationProbe
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@DisplayName("CookieOAuth2AuthorizationRequestRepository")
class CookieOAuth2AuthorizationRequestRepositoryTest {

    @Test
    @DisplayName("OAuth2 authorization request를 쿠키에 저장하고 다시 조회한다")
    fun saveAndLoadAuthorizationRequest() {
        val repository = CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)
        val response = MockHttpServletResponse()
        val authorizationRequest = authorizationRequest()

        repository.saveAuthorizationRequest(
            authorizationRequest,
            MockHttpServletRequest(),
            response
        )

        val cookie = assertNotNull(response.getCookie("__Host-Http-oauth2-request"))
        val request = MockHttpServletRequest().apply {
            setCookies(cookie)
        }
        val loaded = repository.loadAuthorizationRequest(request)

        assertEquals(authorizationRequest.authorizationUri, loaded?.authorizationUri)
        assertEquals(authorizationRequest.clientId, loaded?.clientId)
        assertEquals(authorizationRequest.redirectUri, loaded?.redirectUri)
        assertEquals(authorizationRequest.state, loaded?.state)
        assertEquals(authorizationRequest.scopes, loaded?.scopes)
    }

    @Test
    @DisplayName("요청이 http로 들어와도 브라우저가 `__Host-Http-` 쿠키로 받는 속성을 모두 붙인다")
    fun saveWithHostPrefixAttributes() {
        val response = MockHttpServletResponse()

        CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)
            .saveAuthorizationRequest(authorizationRequest(), MockHttpServletRequest(), response)

        val cookie = assertNotNull(response.getCookie("__Host-Http-oauth2-request"))
        assertTrue(cookie.secure)
        assertTrue(cookie.isHttpOnly)
        assertEquals("/", cookie.path)
        assertNull(cookie.domain)
        assertEquals("Lax", cookie.getAttribute("SameSite"))
    }

    @Test
    @DisplayName("OAuth2 authorization request를 제거할 때 기존 값을 반환하고 쿠키를 만료한다")
    fun removeAuthorizationRequest() {
        val repository = CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)
        val saveResponse = MockHttpServletResponse()
        val authorizationRequest = authorizationRequest()
        repository.saveAuthorizationRequest(authorizationRequest, MockHttpServletRequest(), saveResponse)
        val cookie = assertNotNull(saveResponse.getCookie("__Host-Http-oauth2-request"))
        val request = MockHttpServletRequest().apply {
            setCookies(cookie)
        }
        val removeResponse = MockHttpServletResponse()

        val removed = repository.removeAuthorizationRequest(request, removeResponse)

        assertEquals(authorizationRequest.state, removed?.state)
        assertEquals(0, removeResponse.getCookie("__Host-Http-oauth2-request")?.maxAge)
    }

    @Test
    @DisplayName("서명이 맞지 않는 OAuth2 authorization request 쿠키는 사용하지 않는다")
    fun rejectTamperedCookie() {
        val repository = CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)
        val saveResponse = MockHttpServletResponse()
        repository.saveAuthorizationRequest(authorizationRequest(), MockHttpServletRequest(), saveResponse)
        val cookie = assertNotNull(saveResponse.getCookie("__Host-Http-oauth2-request"))
        cookie.value = "${cookie.value.substringBefore(".")}.tampered-signature"
        val request = MockHttpServletRequest().apply {
            setCookies(cookie)
        }

        val loaded = repository.loadAuthorizationRequest(request)

        assertEquals(null, loaded)
    }

    @Test
    @DisplayName("서명이 맞아도 authorization request가 아닌 직렬화 객체는 되읽지 않는다")
    fun rejectSerializedObject() {
        val repository = CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(DeserializationProbe()) }

        val loaded = repository.loadAuthorizationRequest(signedRequest(encode(bytes.toByteArray())))

        assertNull(loaded)
        assertEquals(0, DeserializationProbe.readCount)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "not json",
            "{}",
            """{"@class":"java.util.ArrayList"}""",
            """{"@class":"org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest","authorizationGrantType":{"value":"authorization_code"}}""",
        ]
    )
    @DisplayName("서명이 맞아도 authorization request로 복원할 수 없는 JSON은 저장된 요청이 없는 것으로 본다")
    fun rejectUnrestorableJson(json: String) {
        val repository = CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)

        assertNull(repository.loadAuthorizationRequest(signedRequest(encode(json.toByteArray()))))
    }

    @Test
    @DisplayName("서명이 맞아도 Base64가 아닌 값은 저장된 요청이 없는 것으로 본다")
    fun rejectNonBase64() {
        val repository = CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)

        assertNull(repository.loadAuthorizationRequest(signedRequest("not*base64")))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "not*base64", "MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMQ=="])
    @DisplayName("비밀 값이 base64가 아니거나 32바이트보다 짧으면 만들지 않는다")
    fun rejectInvalidSecret(secret: String) {
        assertFailsWith<IllegalArgumentException> { CookieOAuth2AuthorizationRequestRepository(secret) }
    }

    @Test
    @DisplayName("callback 검증에 쓰는 attributes와 추가 parameter를 그대로 복원한다")
    fun restoreAttributesAndParameters() {
        val repository = CookieOAuth2AuthorizationRequestRepository(SIGNING_SECRET)
        val response = MockHttpServletResponse()
        val saved = OAuth2AuthorizationRequest.from(authorizationRequest())
            .attributes(mapOf("registration_id" to "google", "nonce" to "nonce", "code_verifier" to "verifier"))
            .additionalParameters(mapOf("nonce" to "hashed-nonce", "code_challenge" to "challenge"))
            .build()
        repository.saveAuthorizationRequest(saved, MockHttpServletRequest(), response)
        val request = MockHttpServletRequest().apply { setCookies(assertNotNull(response.getCookie("__Host-Http-oauth2-request"))) }

        val loaded = assertNotNull(repository.loadAuthorizationRequest(request))

        assertEquals(saved.attributes, loaded.attributes)
        assertEquals(saved.additionalParameters, loaded.additionalParameters)
        assertEquals(saved.authorizationRequestUri, loaded.authorizationRequestUri)
        assertEquals(saved.responseType, loaded.responseType)
    }

    private fun signedRequest(payload: String): MockHttpServletRequest {
        return MockHttpServletRequest().apply {
            setCookies(Cookie("__Host-Http-oauth2-request", "$payload.${signature(payload)}"))
        }
    }

    private fun encode(bytes: ByteArray): String {
        return Base64.getUrlEncoder().encodeToString(bytes)
    }

    private fun signature(payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(Base64.getDecoder().decode(SIGNING_SECRET), "HmacSHA256"))
        return Base64.getUrlEncoder().encodeToString(mac.doFinal(payload.toByteArray()))
    }

    private fun authorizationRequest(): OAuth2AuthorizationRequest {
        return OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
            .clientId("client-id")
            .redirectUri("http://localhost/login/oauth2/code/google")
            .scopes(setOf("email", "profile"))
            .state("state")
            .build()
    }

    companion object {
        private const val SIGNING_SECRET = "dGVzdC1jb29raWUtc2VjcmV0LXRlc3QtY29va2llLXNlY3JldA=="
    }
}
