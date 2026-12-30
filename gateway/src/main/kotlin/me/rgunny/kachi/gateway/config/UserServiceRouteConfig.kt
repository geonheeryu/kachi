package me.rgunny.kachi.gateway.config

import me.rgunny.kachi.gateway.adapter.inbound.web.ForwardedHeaders
import me.rgunny.kachi.gateway.adapter.inbound.web.UpstreamFailureResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.login.BrowserKeyFilter
import me.rgunny.kachi.gateway.adapter.inbound.web.login.LoginRequiredFilter
import me.rgunny.kachi.gateway.adapter.inbound.web.login.PreviousLoginFilter
import org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri
import org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route
import org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.ServerResponse

/**
 * user-service로 전달하는 경로와 method의 목록.
 *
 * 여기에 없는 요청은 어느 서비스로도 가지 않는다.
 * 경로의 변수는 형식까지 적어, 인코딩한 `/`나 `..`로 다른 경로를 부르지 못하게 한다.
 */
@Configuration
class UserServiceRouteConfig(
    private val properties: GatewayProperties,
    private val previousLoginFilter: PreviousLoginFilter
) {

    @Bean
    fun userApiRoutes(): RouterFunction<ServerResponse> {
        return route("user-api")
            .GET("/api/v1/me", http())
            .GET("/api/v1/me/keywords", http())
            .POST("/api/v1/me/keywords", http())
            .PATCH("/api/v1/me/keywords/$UUID_VARIABLE", http())
            .DELETE("/api/v1/me/keywords/$UUID_VARIABLE", http())
            .GET("/api/v1/me/channel-bindings", http())
            .PUT("/api/v1/me/channel-bindings/$CHANNEL_VARIABLE", http())
            .DELETE("/api/v1/me/channel-bindings/$CHANNEL_VARIABLE", http())
            .before(uri(properties.userServiceUrl))
            .before(ForwardedHeaders::keepForApi)
            .filter(LoginRequiredFilter())
            .onError(ResourceAccessException::class.java, UpstreamFailureResponse::of)
            .build()
    }

    @Bean
    fun socialLoginRoutes(): RouterFunction<ServerResponse> {
        return route("social-login")
            .GET("/oauth2/authorization/$PROVIDER_VARIABLE", http())
            .before(uri(properties.userServiceUrl))
            .before(ForwardedHeaders::keepForSocialLogin)
            .filter(previousLoginFilter)
            .onError(ResourceAccessException::class.java, UpstreamFailureResponse::of)
            .build()
    }

    @Bean
    fun socialLoginCallbackRoutes(): RouterFunction<ServerResponse> {
        return route("social-login-callback")
            .GET("/login/oauth2/code/$PROVIDER_VARIABLE", http())
            .before(uri(properties.userServiceUrl))
            .before(ForwardedHeaders::keepForSocialLogin)
            .filter(BrowserKeyFilter())
            .onError(ResourceAccessException::class.java, UpstreamFailureResponse::of)
            .build()
    }

    companion object {

        private const val UUID_VARIABLE = "{id:[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}}"
        private const val CHANNEL_VARIABLE = "{channel:SLACK|DISCORD}"
        private const val PROVIDER_VARIABLE = "{provider:google|kakao|naver}"
    }
}
