package me.rgunny.kachi.user.adapter.outbound.withdrawal

import me.rgunny.kachi.user.adapter.outbound.withdrawal.dto.KakaoErrorResponse
import me.rgunny.kachi.user.application.port.outbound.withdrawal.KakaoUnlinkPort
import me.rgunny.kachi.user.application.port.outbound.withdrawal.model.KakaoUnlinkResult
import me.rgunny.kachi.user.domain.ProviderUserId
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse
import org.springframework.web.client.RestClientException

/**
 * 카카오 연결 해제 API를 어드민 키로 부르는 어댑터.
 *
 * 카카오의 오류 본문에 회원번호가 있을 수 있어 본문을 로그에 적지 않는다.
 */
class KakaoUnlinkAdapter(
    private val restClient: RestClient,
    private val adminKey: String
) : KakaoUnlinkPort {

    override fun unlink(kakaoMemberId: ProviderUserId): KakaoUnlinkResult {
        val form = LinkedMultiValueMap<String, String>().apply {
            add("target_id_type", "user_id")
            add("target_id", kakaoMemberId.value)
        }
        return try {
            restClient.post()
                .uri(UNLINK_PATH)
                .header(HttpHeaders.AUTHORIZATION, "KakaoAK $adminKey")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchangeForRequiredValue { _, response -> classify(response) }
        } catch (e: RestClientException) {
            log.warn("카카오 연결 해제 요청이 응답 없이 끝남. cause={}", (e.cause ?: e).javaClass.simpleName)
            KakaoUnlinkResult.FAILED
        }
    }

    private fun classify(response: ConvertibleClientHttpResponse): KakaoUnlinkResult {
        if (response.statusCode.is2xxSuccessful) {
            return KakaoUnlinkResult.UNLINKED
        }
        val code = errorCode(response)
        return when (code) {
            NOT_LINKED -> KakaoUnlinkResult.UNLINKED
            ACCOUNT_DORMANT_OR_MISSING -> KakaoUnlinkResult.ACCOUNT_UNAVAILABLE
            else -> {
                log.warn("카카오가 연결 해제를 거절함. status={}, code={}", response.statusCode.value(), code)
                KakaoUnlinkResult.FAILED
            }
        }
    }

    private fun errorCode(response: ConvertibleClientHttpResponse): Int? {
        return try {
            response.bodyTo(KakaoErrorResponse::class.java)?.code
        } catch (e: RestClientException) {
            null
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(KakaoUnlinkAdapter::class.java)
        private const val UNLINK_PATH = "/v1/user/unlink"

        /** 앱과 연결되지 않은 사용자. */
        private const val NOT_LINKED = -101

        /** 휴면이거나 없는 카카오 계정. */
        private const val ACCOUNT_DORMANT_OR_MISSING = -103
    }
}
