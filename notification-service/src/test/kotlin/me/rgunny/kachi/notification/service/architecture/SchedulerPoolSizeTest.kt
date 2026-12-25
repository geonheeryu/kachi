package me.rgunny.kachi.notification.service.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import kotlin.test.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.core.io.ClassPathResource
import org.springframework.scheduling.annotation.Scheduled

@DisplayName("scheduler pool 크기")
class SchedulerPoolSizeTest {

    @Test
    @DisplayName("스레드가 @Scheduled 작업 수만큼 있어 발행이 길어져도 밀림 측정이 돈다")
    fun allocateThreadPerScheduledTask() {
        val scheduledMethods = ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .importPackages("me.rgunny.kachi.notification.service")
            .flatMap { it.methods }
            .count { it.isAnnotatedWith(Scheduled::class.java) }

        assertEquals(scheduledMethods, configuredPoolSize())
    }

    private fun configuredPoolSize(): Int {
        val factory = YamlPropertiesFactoryBean()
        factory.setResources(ClassPathResource("application.yaml"))
        val yaml = requireNotNull(factory.getObject()) { "application.yaml을 읽지 못했습니다" }

        return yaml.getValue("spring.task.scheduling.pool.size").toString().toInt()
    }
}
