package me.rgunny.kachi.gateway.config

import java.time.Duration
import me.rgunny.kachi.gateway.adapter.inbound.web.IndexPageResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.CacheControl
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.RouterFunctions.route
import org.springframework.web.servlet.function.ServerResponse

/**
 * 화면 파일을 주는 경로의 설정.
 */
@Configuration
class WebPageConfig : WebMvcConfigurer {

    /** 브라우저가 직접 열 수 있는 화면의 주소를 정하는 함수. */
    @Bean
    fun webPageRoutes(): RouterFunction<ServerResponse> {
        val routes = route()
        PAGE_PATHS.forEach { path ->
            routes.GET(path, IndexPageResponse::of)
            routes.HEAD(path, IndexPageResponse::of)
        }
        return routes.build()
    }

    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        // 이름에 내용의 해시가 든 파일
        registry.addResourceHandler("/assets/**")
            .addResourceLocations("classpath:/web/assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).immutable())
        registry.addResourceHandler("/favicon.svg")
            .addResourceLocations("classpath:/web/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(1)))
    }

    private companion object {
        val PAGE_PATHS = listOf("/", "/login", "/channels", "/received", "/me")
    }
}
