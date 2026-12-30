package me.rgunny.kachi.gateway.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletRequest
import me.rgunny.kachi.gateway.adapter.inbound.web.GatewayError
import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 화면이 쓰기 요청에 넣을 CSRF token을 주는 API.
 */
@RestController
class CsrfController {

    @GetMapping("/csrf")
    fun get(request: HttpServletRequest, csrfToken: CsrfToken): ResponseEntity<Map<String, Any?>> {
        if (!LoginSession.exists(request)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(GatewayError.LOGIN_REQUIRED.body)
        }

        return ResponseEntity.ok(
            mapOf(
                "success" to true,
                "data" to mapOf("headerName" to csrfToken.headerName, "token" to csrfToken.token),
                "error" to null
            )
        )
    }
}
