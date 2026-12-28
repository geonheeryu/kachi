package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.InvalidLoginCodeException
import me.rgunny.kachi.user.application.port.inbound.auth.ExchangeLoginCodeUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.IssueAuthTokensUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.IssueLoginCodeUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.ExchangeLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensResult
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeResult
import me.rgunny.kachi.user.application.port.outbound.auth.LoginCodeStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredLoginCode
import me.rgunny.kachi.user.application.token.BrowserKeyHash
import me.rgunny.kachi.user.application.token.LoginCode
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * 로그인 코드의 발급과 교환을 맡는 서비스.
 */
@Service
class LoginCodeService(
    private val loginCodeStorePort: LoginCodeStorePort,
    private val activeUserValidator: ActiveUserValidator,
    private val issueAuthTokensUseCase: IssueAuthTokensUseCase
) : IssueLoginCodeUseCase, ExchangeLoginCodeUseCase {

    override fun issue(command: IssueLoginCodeCommand): IssueLoginCodeResult {
        val user = activeUserValidator.get(command.userId)
        val code = LoginCode.issue()

        loginCodeStorePort.save(code.value, StoredLoginCode(user.id, command.browserKeyHash.value), CODE_TTL)

        return IssueLoginCodeResult(code)
    }

    override fun exchange(command: ExchangeLoginCodeCommand): IssueAuthTokensResult {
        val stored = loginCodeStorePort.consume(command.code) ?: throw InvalidLoginCodeException()

        if (!BrowserKeyHash.of(stored.browserKeyHash).matches(command.browserKey)) {
            throw InvalidLoginCodeException()
        }

        return issueAuthTokensUseCase.issue(IssueAuthTokensCommand(stored.userId))
    }

    private companion object {
        /** 브라우저가 redirect를 따라가 gateway가 교환할 때까지의 시간. */
        val CODE_TTL: Duration = Duration.ofMinutes(1)
    }
}
