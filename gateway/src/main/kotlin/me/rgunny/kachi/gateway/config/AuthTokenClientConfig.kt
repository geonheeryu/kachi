package me.rgunny.kachi.gateway.config

import java.time.Duration
import me.rgunny.kachi.gateway.adapter.outbound.auth.AuthTokenHttpAdapter
import me.rgunny.kachi.gateway.application.port.outbound.auth.AuthTokenPort
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.http.client.HttpRedirects
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.RestClient

/**
 * user-service의 internal 인증 API를 부르는 client의 설정.
 */
@Configuration
class AuthTokenClientConfig {

    @Bean
    fun authTokenPort(properties: GatewayProperties, builder: RestClient.Builder): AuthTokenPort {
        val settings = HttpClientSettings.defaults()
            .withTimeouts(CONNECT_TIMEOUT, READ_TIMEOUT)
            // redirect를 따라가면 서비스 토큰이 다른 주소로 나갈 수 있음
            .withRedirects(HttpRedirects.DONT_FOLLOW)

        return AuthTokenHttpAdapter(
            builder
                .baseUrl(properties.userServiceUrl)
                .defaultHeader(SERVICE_TOKEN_HEADER, properties.serviceToken)
                .requestFactory(ClientHttpRequestFactoryBuilder.jdk().build(settings))
                .build()
        )
    }

    private companion object {

        const val SERVICE_TOKEN_HEADER = "X-Internal-Token"
        val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(1)

        /** user-service의 MySQL과 Redis만 거치는 요청이라 소셜 로그인의 제한 시간보다 짧은 값. */
        val READ_TIMEOUT: Duration = Duration.ofSeconds(4)
    }
}
