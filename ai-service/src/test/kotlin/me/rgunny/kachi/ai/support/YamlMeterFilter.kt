package me.rgunny.kachi.ai.support

import io.micrometer.core.instrument.config.MeterFilter
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsProperties
import org.springframework.boot.micrometer.metrics.autoconfigure.PropertiesMeterFilter
import org.springframework.core.io.ClassPathResource

/**
 * main yaml의 `management.metrics` 설정을 담은 [MeterFilter]를 만드는 도구.
 */
object YamlMeterFilter {

    /**
     * [yamlResources]를 순서대로 읽어 filter 하나로 묶는 함수.
     *
     * 뒤에 읽은 파일의 같은 key가 앞의 값을 덮는다.
     */
    fun of(vararg yamlResources: String): MeterFilter {
        val factory = YamlPropertiesFactoryBean()
        factory.setResources(*yamlResources.map { ClassPathResource(it) }.toTypedArray())
        val yaml = requireNotNull(factory.getObject()) { "${yamlResources.joinToString()}을 읽지 못했습니다" }
        // 자리표시(`${}`)가 든 다른 설정은 묶는 대상이 아님
        val metrics = yaml.filterKeys { it.toString().startsWith(PREFIX) }

        return PropertiesMeterFilter(
            Binder(MapConfigurationPropertySource(metrics)).bind(PREFIX, MetricsProperties::class.java).get()
        )
    }

    private const val PREFIX = "management.metrics"
}
