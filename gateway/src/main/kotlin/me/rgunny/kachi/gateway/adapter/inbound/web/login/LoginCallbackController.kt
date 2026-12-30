package me.rgunny.kachi.gateway.adapter.inbound.web.login

import jakarta.servlet.http.HttpServletRequest
import java.net.URI
import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import me.rgunny.kachi.gateway.application.exception.AuthServiceException
import me.rgunny.kachi.gateway.application.exception.LoginRejectedException
import me.rgunny.kachi.gateway.application.port.inbound.session.ExchangeLoginCodeUseCase
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.CookieValue
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 소셜 로그인을 마친 브라우저의 로그인 세션을 만들고 화면으로 돌려보내는 API.
 */
@RestController
class LoginCallbackController(
    private val exchangeLoginCodeUseCase: ExchangeLoginCodeUseCase
) {

    @GetMapping("/login/callback")
    fun finish(
        @RequestParam(required = false) code: String?,
        @RequestParam(required = false) error: String?,
        @CookieValue(BrowserKeyCookie.NAME, required = false) browserKey: String?,
        request: HttpServletRequest
    ): ResponseEntity<Unit> {
        if (code.isNullOrBlank() || browserKey.isNullOrBlank()) {
            return redirect(failurePath(error))
        }

        val tokens = try {
            exchangeLoginCodeUseCase.exchange(code, browserKey)
        } catch (_: LoginRejectedException) {
            return redirect(failurePath(LOGIN_FAILED))
        } catch (exception: AuthServiceException) {
            log.warn("로그인 코드를 교환하지 못함: cause={}", exception.cause?.javaClass?.simpleName)
            return redirect(failurePath(LOGIN_FAILED))
        }
        LoginSession.start(request, tokens)

        return redirect(HOME_PATH)
    }

    private fun failurePath(reason: String?): String {
        return "/login?error=${reason?.takeIf(REASON_FORMAT::matches) ?: LOGIN_FAILED}"
    }

    private fun redirect(path: String): ResponseEntity<Unit> {
        return ResponseEntity.status(HttpStatus.FOUND)
            .location(URI.create(path))
            .header(HttpHeaders.SET_COOKIE, BrowserKeyCookie.expired().toString())
            .build()
    }

    private companion object {

        const val HOME_PATH = "/"
        const val LOGIN_FAILED = "login_failed"

        /**
         * user-service가 보내는 사유의 형식.
         *
         * 요청이 적은 다른 글자는 주소에 싣지 않는다.
         */
        val REASON_FORMAT = Regex("[a-z_]{1,32}")
        val log = LoggerFactory.getLogger(LoginCallbackController::class.java)
    }
}
