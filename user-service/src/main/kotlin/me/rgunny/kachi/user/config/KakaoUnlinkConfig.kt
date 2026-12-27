package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.adapter.outbound.withdrawal.KakaoUnlinkAdapter
import me.rgunny.kachi.user.application.port.outbound.withdrawal.KakaoUnlinkPort
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.http.HttpClient

/**
 * 카카오 연결 해제 어댑터의 빈 구성.
 */
@Configuration
@EnableConfigurationProperties(KakaoUnlinkProperties::class)
class KakaoUnlinkConfig {

    @Bean
    fun kakaoUnlinkPort(properties: KakaoUnlinkProperties): KakaoUnlinkPort {
        val httpClient = HttpClient.newBuilder().connectTimeout(properties.connectTimeout).build()
        val requestFactory = JdkClientHttpRequestFactory(httpClient).apply { setReadTimeout(properties.readTimeout) }
        val restClient = RestClient.builder()
            .baseUrl(properties.baseUrl)
            .requestFactory(requestFactory)
            .defaultHeader(HttpHeaders.AUTHORIZATION, "KakaoAK ${properties.adminKey}")
            .build()
        return KakaoUnlinkAdapter(restClient)
    }
}
