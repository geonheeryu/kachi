package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.auth.IssueLoginCodeUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeResult
import me.rgunny.kachi.user.application.token.LoginCode

/** 받은 요청을 남기고 새 로그인 코드를 돌려주거나 정한 예외를 던지는 fake. */
class FakeIssueLoginCodeUseCase(
    private val failure: RuntimeException? = null
) : IssueLoginCodeUseCase {

    val code: LoginCode = LoginCode.issue()
    var command: IssueLoginCodeCommand? = null
        private set

    override fun issue(command: IssueLoginCodeCommand): IssueLoginCodeResult {
        this.command = command
        failure?.let { throw it }

        return IssueLoginCodeResult(code)
    }
}
