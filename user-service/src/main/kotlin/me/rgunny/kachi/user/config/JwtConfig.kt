package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.adapter.outbound.auth.JwtKeySet
import me.rgunny.kachi.user.adapter.outbound.auth.JwtTokenProvider
import me.rgunny.kachi.user.adapter.outbound.auth.TokenPublicKeyJwtAdapter
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
@EnableConfigurationProperties(JwtProperties::class)
class JwtConfig {

    @Bean
    fun jwtKeySet(jwtProperties: JwtProperties): JwtKeySet {
        return JwtKeySet(
            base64PrivateKey = jwtProperties.privateKey,
            base64AdditionalPublicKeys = jwtProperties.additionalPublicKeys
        )
    }

    @Bean
    fun jwtTokenProvider(
        jwtKeySet: JwtKeySet,
        jwtProperties: JwtProperties,
        clock: Clock
    ): JwtTokenProvider {
        return JwtTokenProvider(
            keys = jwtKeySet,
            accessTokenTtl = jwtProperties.accessTokenTtl,
            refreshTokenTtl = jwtProperties.refreshTokenTtl,
            clock = clock
        )
    }

    @Bean
    fun tokenPublicKeyJwtAdapter(jwtKeySet: JwtKeySet): TokenPublicKeyJwtAdapter = TokenPublicKeyJwtAdapter(jwtKeySet)
}
