package me.rgunny.kachi.user.config

import me.rgunny.kachi.user.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.user.adapter.inbound.web.JwksController
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.config.annotation.ApiVersionConfigurer
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration
class ApiVersionConfig : WebMvcConfigurer {

    override fun configurePathMatch(configurer: PathMatchConfigurer) {
        configurer.addPathPrefix(ApiVersions.PATH_PREFIX) { handlerType ->
            handlerType.packageName.startsWith("me.rgunny.kachi.user.adapter.inbound.web") && handlerType != JwksController::class.java
        }
    }

    override fun configureApiVersioning(configurer: ApiVersionConfigurer) {
        configurer
            .usePathSegment(1) { path -> path.pathWithinApplication().value().startsWith(ApiVersions.PATH_ROOT) }
            .addSupportedVersions(ApiVersions.V1)
            // 버전이 없는 공개 키 경로의 허용
            .setVersionRequired(false)
    }
}
