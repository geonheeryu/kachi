package me.rgunny.kachi.collector.config

import me.rgunny.kachi.collector.adapter.outbound.keyword.UserServiceKeywordReaderAdapter
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.reactive.function.client.WebClient

@Configuration
@EnableConfigurationProperties(UserServiceKeywordProperties::class)
class UserServiceClientConfig {

    /**
     * user-service 내부 API 호출 전용 WebClient를 만드는 함수.
     */
    @Bean
    fun userServiceWebClient(
        properties: UserServiceKeywordProperties
    ): WebClient {
        return WebClient.builder()
            .baseUrl(properties.baseUrl)
            .defaultHeader(INTERNAL_TOKEN_HEADER, properties.token)
            .codecs { it.defaultCodecs().maxInMemorySize(properties.maxInMemorySize) }
            .build()
    }

    /**
     * user-service 내부 API로 활성 키워드를 읽는 KeywordReaderPort 구현을 만드는 함수.
     */
    @Bean
    fun userServiceKeywordReaderAdapter(
        @Qualifier("userServiceWebClient")
        userServiceWebClient: WebClient,
        properties: UserServiceKeywordProperties
    ): UserServiceKeywordReaderAdapter {
        return UserServiceKeywordReaderAdapter(
            webClient = userServiceWebClient,
            activeKeywordsPath = properties.activeKeywordsPath,
            timeout = properties.timeout
        )
    }

    private companion object {
        const val INTERNAL_TOKEN_HEADER = "X-Internal-Token"
    }
}
