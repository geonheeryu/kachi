package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.InactiveUserException
import me.rgunny.kachi.user.application.exception.InvalidLoginCodeException
import me.rgunny.kachi.user.application.port.inbound.auth.IssueAuthTokensUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.ExchangeLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensResult
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueLoginCodeCommand
import me.rgunny.kachi.user.application.port.outbound.auth.LoginCodeStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredLoginCode
import me.rgunny.kachi.user.application.service.fake.FakeUserPersistencePort
import me.rgunny.kachi.user.application.token.BrowserKeyHash
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserStatus
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@DisplayName("LoginCodeService")
class LoginCodeServiceTest {
    private val userId = UserId.newId()
    private val loginCodeStore = FakeLoginCodeStorePort()
    private val issueAuthTokens = FakeIssueAuthTokensUseCase()

    @Nested
    @DisplayName("issue()")
    inner class Issue {

        @Test
        @DisplayName("코드를 1분 동안 쓸 수 있게 저장한다")
        fun saveCode() {
            val code = service().issue(IssueLoginCodeCommand(userId, BROWSER_KEY_HASH)).code.value

            assertEquals(StoredLoginCode(userId, BROWSER_KEY_HASH.value), loginCodeStore.codes[code])
            assertEquals(Duration.ofMinutes(1), loginCodeStore.ttl)
        }

        @Test
        @DisplayName("발급할 때마다 다른 코드를 만든다")
        fun issueDifferentCodes() {
            val service = service()

            assertNotEquals(
                service.issue(IssueLoginCodeCommand(userId, BROWSER_KEY_HASH)).code.value,
                service.issue(IssueLoginCodeCommand(userId, BROWSER_KEY_HASH)).code.value
            )
        }

        @Test
        @DisplayName("활성 사용자가 아니면 코드를 만들지 않는다")
        fun rejectInactiveUser() {
            assertFailsWith<InactiveUserException> {
                service(UserStatus.DELETED).issue(IssueLoginCodeCommand(userId, BROWSER_KEY_HASH))
            }

            assertTrue(loginCodeStore.codes.isEmpty())
        }
    }

    @Nested
    @DisplayName("exchange()")
    inner class Exchange {

        @Test
        @DisplayName("코드와 난수가 맞으면 그 사용자의 토큰을 발급한다")
        fun exchange() {
            loginCodeStore.codes["code-1"] = StoredLoginCode(userId, BROWSER_KEY_HASH.value)

            val result = service().exchange(ExchangeLoginCodeCommand("code-1", BROWSER_KEY))

            assertEquals(userId, issueAuthTokens.command?.userId)
            assertEquals("access-token", result.accessToken)
        }

        @Test
        @DisplayName("없는 코드는 거부한다")
        fun rejectUnknownCode() {
            assertFailsWith<InvalidLoginCodeException> {
                service().exchange(ExchangeLoginCodeCommand("unknown", BROWSER_KEY))
            }
        }

        @Test
        @DisplayName("난수가 다르면 토큰을 발급하지 않고 코드를 다시 쓸 수 없게 한다")
        fun rejectDifferentBrowser() {
            loginCodeStore.codes["code-1"] = StoredLoginCode(userId, BROWSER_KEY_HASH.value)

            assertFailsWith<InvalidLoginCodeException> {
                service().exchange(ExchangeLoginCodeCommand("code-1", "other-browser-key"))
            }

            assertEquals(null, issueAuthTokens.command)
            assertTrue(loginCodeStore.codes.isEmpty())
        }
    }

    private fun service(status: UserStatus = UserStatus.ACTIVE): LoginCodeService {
        return LoginCodeService(
            loginCodeStorePort = loginCodeStore,
            activeUserValidator = ActiveUserValidator(FakeUserPersistencePort(mapOf(userId to UserTestFixture.user(userId, status)))),
            issueAuthTokensUseCase = issueAuthTokens
        )
    }

    private class FakeLoginCodeStorePort : LoginCodeStorePort {
        val codes = mutableMapOf<String, StoredLoginCode>()
        var ttl: Duration? = null

        override fun save(code: String, loginCode: StoredLoginCode, ttl: Duration) {
            codes[code] = loginCode
            this.ttl = ttl
        }

        override fun consume(code: String): StoredLoginCode? = codes.remove(code)
    }

    private class FakeIssueAuthTokensUseCase : IssueAuthTokensUseCase {
        var command: IssueAuthTokensCommand? = null

        override fun issue(command: IssueAuthTokensCommand): IssueAuthTokensResult {
            this.command = command

            return IssueAuthTokensResult(
                accessToken = "access-token",
                accessTokenExpiresAt = UserTestFixture.NOW.plus(Duration.ofMinutes(15)),
                refreshToken = "refresh-token",
                refreshTokenExpiresAt = UserTestFixture.NOW.plus(Duration.ofDays(14))
            )
        }
    }

    private companion object {
        // RFC 7636 부록 B의 난수와 해시
        const val BROWSER_KEY = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val BROWSER_KEY_HASH = BrowserKeyHash.of("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
    }
}
