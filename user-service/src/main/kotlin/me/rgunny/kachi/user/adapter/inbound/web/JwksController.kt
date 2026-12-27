package me.rgunny.kachi.user.adapter.inbound.web

import me.rgunny.kachi.user.adapter.inbound.web.dto.JwkResponse
import me.rgunny.kachi.user.adapter.inbound.web.dto.JwkSetResponse
import me.rgunny.kachi.user.application.port.inbound.auth.ListTokenPublicKeysUseCase
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 토큰을 검증하는 서비스에 공개 키를 제공하는 API.
 *
 * 응답은 JWT 라이브러리가 읽는 표준 형식이라 `ApiResponse`로 감싸지 않는다.
 */
@RestController
class JwksController(
    private val listTokenPublicKeysUseCase: ListTokenPublicKeysUseCase
) {

    @GetMapping(ApiPaths.JWKS)
    fun getJwks(): JwkSetResponse {
        return JwkSetResponse(listTokenPublicKeysUseCase.listTokenPublicKeys().map(JwkResponse::from))
    }
}
