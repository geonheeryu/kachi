package me.rgunny.kachi.ai.architecture

import com.tngtech.archunit.base.DescribedPredicate.not
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices

/**
 * ai-service의 계층·배치 규칙(ADR 002, 패키지구조.md)을 검증하는 ArchUnit 테스트.
 */
@AnalyzeClasses(
    packages = ["me.rgunny.kachi.ai"],
    importOptions = [ImportOption.DoNotIncludeTests::class, ImportOption.DoNotIncludeJars::class]
)
class ArchitectureTest {

    companion object {

        @ArchTest
        @JvmField
        val layered_architecture: ArchRule = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .withOptionalLayers(true)
            .layer("Domain").definedBy("..domain..")
            .layer("Application").definedBy("..application..")
            .layer("Adapter").definedBy("..adapter..")
            .layer("Config").definedBy("..config..")
            .whereLayer("Adapter").mayOnlyBeAccessedByLayers("Config")
            .whereLayer("Application").mayOnlyBeAccessedByLayers("Adapter", "Config")
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Adapter", "Config")

        @ArchTest
        @JvmField
        val domain_does_not_depend_on_outer_layers: ArchRule = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("..application..", "..adapter..", "..config..")

        @ArchTest
        @JvmField
        val application_service_depends_only_on_ports_not_adapters: ArchRule = noClasses()
            .that().resideInAPackage("..application.service..")
            .should().dependOnClassesThat()
            .resideInAPackage("..adapter..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val application_does_not_depend_on_config: ArchRule = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat()
            .resideInAPackage("..config..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val application_ports_are_independent: ArchRule = noClasses()
            .that().resideInAPackage("..application.port..")
            .should().dependOnClassesThat()
            .resideInAnyPackage("..application.service..", "..adapter..")

        @ArchTest
        @JvmField
        val inbound_adapter_does_not_depend_on_outbound_adapter: ArchRule = noClasses()
            .that().resideInAPackage("..adapter.inbound..")
            .should().dependOnClassesThat()
            .resideInAPackage("..adapter.outbound..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val inbound_adapters_do_not_implement_outbound_ports: ArchRule = noClasses()
            .that().resideInAPackage("..adapter.inbound..")
            .should().implement(JavaClass.Predicates.resideInAPackage("..application.port.outbound.."))
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val outbound_adapters_do_not_depend_on_each_other: ArchRule = slices()
            .matching("..adapter.outbound.(*)..")
            .should().notDependOnEachOther()

        @ArchTest
        @JvmField
        val llm_vendor_packages_do_not_depend_on_each_other: ArchRule = slices()
            .matching("..adapter.outbound.llm.(*)..")
            .should().notDependOnEachOther()

        @ArchTest
        @JvmField
        val llm_root_and_dto_do_not_depend_on_vendor_or_transport: ArchRule = noClasses()
            .that().resideInAnyPackage("..adapter.outbound.llm", "..adapter.outbound.llm.dto..")
            .should().dependOnClassesThat(
                resideInAPackage("..adapter.outbound.llm.*..")
                    .and(not(resideInAPackage("..adapter.outbound.llm.dto..")))
                    .or(
                        resideInAnyPackage(
                            "org.springframework.web.reactive..",
                            "io.netty..",
                            "reactor.."
                        )
                    )
            )
            .because("llm 루트와 llm/dto는 API 규격과 전송 수단을 모른다. 규격별 전송은 vendor 패키지가 LlmCompletionClient로 구현한다 (ADR 030)")

        @ArchTest
        @JvmField
        val outbound_adapter_packages_are_named_after_ports: ArchRule = classes()
            .that().resideInAPackage("..adapter.outbound..")
            .should().resideInAnyPackage(
                "..adapter.outbound.keyword..",
                "..adapter.outbound.llm..",
                "..adapter.outbound.lock..",
                "..adapter.outbound.outbox..",
                "..adapter.outbound.quarantine..",
                "..adapter.outbound.run..",
                "..adapter.outbound.story..",
                "..adapter.outbound.summary..",
                "..adapter.outbound.persistence..",
            )
            .because("adapter/outbound 1단은 그 어댑터가 구현하는 포트 패키지의 이름이다. 포트가 다른 어댑터들이 같은 구현 클래스를 함께 쓸 때만 기술 이름을 쓴다 (docs/패키지구조.md)")

        @ArchTest
        @JvmField
        val no_package_cycles: ArchRule = slices()
            .matching("me.rgunny.kachi.ai.(*)..")
            .should().beFreeOfCycles()

        @ArchTest
        @JvmField
        val domain_is_free_of_spring_stereotypes: ArchRule = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith("org.springframework.stereotype.Component")
            .orShould().beAnnotatedWith("org.springframework.stereotype.Service")
            .orShould().beAnnotatedWith("org.springframework.stereotype.Repository")
            .orShould().beAnnotatedWith("org.springframework.stereotype.Controller")
            .orShould().beAnnotatedWith("org.springframework.web.bind.annotation.RestController")

        @ArchTest
        @JvmField
        val outbound_port_roots_hold_only_interfaces: ArchRule = classes()
            .that().resideInAPackage("..application.port.outbound.*")
            .and().areTopLevelClasses()
            .should().beInterfaces()

        @ArchTest
        @JvmField
        val inbound_port_roots_hold_only_interfaces: ArchRule = classes()
            .that().resideInAPackage("..application.port.inbound.*")
            .and().areTopLevelClasses()
            .should().beInterfaces()

        @ArchTest
        @JvmField
        val rest_controllers_only_in_web_inbound_adapter: ArchRule = classes()
            .that().areAnnotatedWith("org.springframework.web.bind.annotation.RestController")
            .should().resideInAPackage("..adapter.inbound.web..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val rest_controller_advice_only_in_web_inbound_adapter: ArchRule = classes()
            .that().areAnnotatedWith("org.springframework.web.bind.annotation.RestControllerAdvice")
            .should().resideInAPackage("..adapter.inbound.web..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val mongo_documents_only_in_persistence_adapter: ArchRule = classes()
            .that().areAnnotatedWith("org.springframework.data.mongodb.core.mapping.Document")
            .should().resideInAPackage("..adapter.outbound.persistence..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val mongo_repositories_only_in_persistence_adapter: ArchRule = classes()
            .that().haveSimpleNameEndingWith("MongoRepository")
            .should().resideInAPackage("..adapter.outbound.persistence..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val configuration_properties_only_in_config: ArchRule = classes()
            .that().areAnnotatedWith("org.springframework.boot.context.properties.ConfigurationProperties")
            .should().resideInAPackage("..config..")
            .allowEmptyShould(true)

        @ArchTest
        @JvmField
        val micrometer_only_in_monitoring_adapter: ArchRule = noClasses()
            .that().resideOutsideOfPackage("..adapter.monitoring..")
            .should().dependOnClassesThat()
            .resideInAPackage("io.micrometer..")
            .because("값의 이름과 tag를 정하는 코드는 adapter/monitoring에만 둔다 (docs/모니터링.md)")
    }
}
