package me.rgunny.kachi.user.adapter.outbound.withdrawal

import me.rgunny.kachi.user.application.port.outbound.withdrawal.model.KakaoUnlinkResult
import me.rgunny.kachi.user.domain.ProviderUserId
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.ResponseCreator
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.io.IOException
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@DisplayName("KakaoUnlinkAdapter")
@ExtendWith(OutputCaptureExtension::class)
class KakaoUnlinkAdapterTest {

    private val builder = RestClient.builder().baseUrl("https://kapi.example.com")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val adapter = KakaoUnlinkAdapter(builder.build(), ADMIN_KEY)

    @Test
    @DisplayName("어드민 키와 회원번호를 보내고, 카카오가 연결을 끊으면 UNLINKED를 반환한다")
    fun unlinkMember() {
        server.expect(requestTo("https://kapi.example.com/v1/user/unlink"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "KakaoAK $ADMIN_KEY"))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
            .andExpect(content().formDataContains(mapOf("target_id_type" to "user_id", "target_id" to MEMBER_ID)))
            .andRespond(withSuccess("""{"id":$MEMBER_ID}""", MediaType.APPLICATION_JSON))

        assertEquals(KakaoUnlinkResult.UNLINKED, unlink())
        server.verify()
    }

    @ParameterizedTest(name = "HTTP {0}, code {1} -> {2}")
    @CsvSource(
        "400, -101, UNLINKED",
        "400, -103, ACCOUNT_UNAVAILABLE",
        "400, -1, FAILED",
        "400, -10, FAILED",
        "401, -401, FAILED",
        "403, -3, FAILED",
        "503, -9798, FAILED"
    )
    @DisplayName("카카오의 오류 코드로 결과를 정한다")
    fun classifyErrorCode(status: Int, code: Int, expected: KakaoUnlinkResult) {
        respond(errorResponse(status, code))

        assertEquals(expected, unlink())
    }

    @Test
    @DisplayName("오류 본문이 JSON이 아니면 상태 코드를 로그에 적고 FAILED를 반환한다")
    fun failOnUnreadableBody(output: CapturedOutput) {
        respond(withStatus(HttpStatus.BAD_GATEWAY).contentType(MediaType.TEXT_HTML).body("<html></html>"))

        assertEquals(KakaoUnlinkResult.FAILED, unlink())
        assertContains(output.all, "status=502, code=null")
    }

    @Test
    @DisplayName("응답을 받지 못하면 FAILED를 반환한다")
    fun failWithoutResponse(output: CapturedOutput) {
        respond(withException(IOException("$MEMBER_ID 연결 끊김")))

        assertEquals(KakaoUnlinkResult.FAILED, unlink())
        assertContains(output.all, "cause=IOException")
        assertFalse(MEMBER_ID in output.all)
    }

    @Test
    @DisplayName("실패 로그에 회원번호를 적지 않는다")
    fun hideMemberIdFromLog(output: CapturedOutput) {
        respond(errorResponse(status = 400, code = -2))

        unlink()

        assertContains(output.all, "status=400, code=-2")
        assertFalse(MEMBER_ID in output.all)
    }

    private fun respond(response: ResponseCreator) {
        server.expect(requestTo("https://kapi.example.com/v1/user/unlink")).andRespond(response)
    }

    private fun errorResponse(status: Int, code: Int): ResponseCreator {
        return withStatus(HttpStatus.valueOf(status))
            .contentType(MediaType.APPLICATION_JSON)
            .body("""{"msg":"user $MEMBER_ID error","code":$code}""")
    }

    private fun unlink(): KakaoUnlinkResult = adapter.unlink(ProviderUserId.of(MEMBER_ID))

    companion object {
        private const val ADMIN_KEY = "test-kakao-admin-key"
        private const val MEMBER_ID = "3141592653"
    }
}
