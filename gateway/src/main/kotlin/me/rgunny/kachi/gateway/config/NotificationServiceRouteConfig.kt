package me.rgunny.kachi.gateway.config

import me.rgunny.kachi.gateway.adapter.inbound.web.ForwardedHeaders
import me.rgunny.kachi.gateway.adapter.inbound.web.UpstreamFailureResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.login.AccessTokenRelayFilter
import org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri
import org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route
import org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.ServerResponse

/**
 * notification-service로 전달하는 경로와 method의 목록.
 *
 * notification-service의 접수 API와 운영 API에는 인증이 없다.
 */
@Configuration
class NotificationServiceRouteConfig(
    private val properties: GatewayProperties,
    private val accessTokenRelayFilter: AccessTokenRelayFilter
) {

    @Bean
    fun receivedNotificationRoutes(): RouterFunction<ServerResponse> {
        return route("received-notification")
            .GET("/api/v1/me/notifications", http())
            .before(uri(properties.notificationServiceUrl))
            .before(ForwardedHeaders::keepForApi)
            .filter(accessTokenRelayFilter)
            .onError(ResourceAccessException::class.java, UpstreamFailureResponse::of)
            .build()
    }
}
