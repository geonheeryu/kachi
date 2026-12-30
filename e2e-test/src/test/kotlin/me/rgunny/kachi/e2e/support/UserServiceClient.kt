package me.rgunny.kachi.e2e.support

import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * user-service의 실제 API로 사용자·채널 바인딩·구독을 만든다. DB에 직접 넣지 않는다 — 주소 암호화와 바인딩 생명주기를 그대로 탄다.
 */
class UserServiceClient(
    private val baseUrl: String,
    private val http: JsonHttp,
    private val googleOAuth: TestGoogleOAuthServer,
    private val serviceTokens: ServiceTokens
) {
    private val browser = OAuthLoginBrowser(baseUrl, http, serviceTokens.gateway)

    /** 새 Google 계정으로 로그인해 가입한 사용자의 id와 access token을 돌려주는 함수. */
    fun registerUser(label: String): RegisteredUser {
        val suffix = UUID.randomUUID().toString().take(8)
        val account = TestGoogleAccount(
            id = UUID.randomUUID().toString(),
            email = "$label-$suffix@kachi.e2e",
            name = "$label-$suffix"
        )
        googleOAuth.addAccount(account)
        val accessToken = browser.loginWithGoogle(account)
        return RegisteredUser(userId = me(accessToken).path("id").asText(), accessToken = accessToken)
    }

    /** [accessToken]의 사용자 정보를 조회하는 함수. */
    fun me(accessToken: String): JsonNode {
        return http.get("$baseUrl/api/v1/me", accessToken).expect(200).data
    }

    fun bindSlack(user: RegisteredUser, path: String = UUID.randomUUID().toString()) {
        http.put(
            "$baseUrl/api/v1/me/channel-bindings/SLACK",
            mapOf("webhookUrl" to "$SLACK_WEBHOOK_PREFIX$path"),
            user.accessToken
        ).expect(200, 201)
    }

    fun bindDiscord(user: RegisteredUser, path: String = UUID.randomUUID().toString()) {
        http.put(
            "$baseUrl/api/v1/me/channel-bindings/DISCORD",
            mapOf("webhookUrl" to "$DISCORD_WEBHOOK_PREFIX$path"),
            user.accessToken
        ).expect(200, 201)
    }

    /** Telegram은 링크 발급 -> 봇이 chat id를 연결하는 두 단계다. 두 번째 단계는 봇이 부르는 internal API를 그대로 부른다. */
    fun bindTelegram(user: RegisteredUser, chatId: String = (100_000_000L + (Math.random() * 899_999_999).toLong()).toString()) {
        val link = http.put("$baseUrl/api/v1/me/channel-bindings/TELEGRAM", bearer = user.accessToken).expect(200)
        val token = link.data.path("linkUrl").asText().substringAfter("?start=")
        check(token.isNotBlank()) { "telegram link token이 없다: ${link.rawBody}" }
        http.post(
            "$baseUrl/api/v1/internal/channel-bindings/telegram/link",
            mapOf("token" to token, "chatId" to chatId),
            serviceToken = serviceTokens.telegramBinding
        ).expect(204)
    }

    fun subscribe(user: RegisteredUser, keyword: String, channels: Set<String>) {
        http.post(
            "$baseUrl/api/v1/me/keywords",
            mapOf("name" to keyword, "channels" to channels),
            user.accessToken
        ).expect(200, 201)
    }

    /** 관리자와 그들이 바인딩한 채널. routing이 격리 알림 수신자를 고를 때 부르는 것과 같은 API다. */
    fun admins(): Map<String, List<String>> {
        val response = http.get("$baseUrl/api/v1/internal/users?role=ADMIN", serviceToken = serviceTokens.routing).expect(200)
        return response.data.associate { node ->
            val channelsNode = node.path("channels")
            val channels: List<String> = (0 until channelsNode.size()).map { channelsNode.get(it).asText() }
            node.path("userId").asText() to channels
        }
    }

    /** 관리자로 로그인해 access token을 받는 함수. */
    fun loginAdmin(password: String): String {
        val response = http.post(
            "$baseUrl/api/v1/internal/auth/admin/login",
            mapOf("loginId" to KachiCluster.ADMIN_LOGIN_ID, "password" to password),
            serviceToken = serviceTokens.gateway
        ).expect(200)
        return response.data.path("accessToken").asText()
    }

    companion object {
        const val SLACK_WEBHOOK_PREFIX = "https://hooks.slack.com/services/E2E/"
        const val DISCORD_WEBHOOK_PREFIX = "https://discord.com/api/webhooks/000000/"
    }
}

/**
 * 가입한 사용자의 id와 로그인해 받은 access token.
 */
data class RegisteredUser(val userId: String, val accessToken: String)
