package me.rgunny.kachi.collector.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * user-service 활성 키워드 조회의 설정.
 *
 * data class면 toString에 [token]이 드러난다.
 */
@ConfigurationProperties(prefix = UserServiceKeywordProperties.PREFIX)
class UserServiceKeywordProperties(
    val baseUrl: String,
    /** user-service가 호출자를 알아보는 서비스 토큰(ADR 068). */
    val token: String,
    val activeKeywordsPath: String,
    val timeout: Duration,
    val maxInMemorySize: Int,
) {

    init {
        require(token.isNotBlank()) { NO_TOKEN_MESSAGE }
    }

    companion object {
        const val PREFIX = "kachi.collector.clients.user-service"
        const val NO_TOKEN_MESSAGE = "user-service에 보낼 서비스 토큰이 없습니다. `$PREFIX.token`을 지정하십시오"
    }
}
