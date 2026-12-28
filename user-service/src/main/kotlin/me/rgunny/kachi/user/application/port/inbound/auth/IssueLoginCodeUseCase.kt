package me.rgunny.kachi.user.application.port.inbound.auth

import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeResult

/**
 * 소셜 로그인에 성공한 사용자의 로그인 코드 발급.
 */
interface IssueLoginCodeUseCase {

    fun issue(command: IssueLoginCodeCommand): IssueLoginCodeResult
}
