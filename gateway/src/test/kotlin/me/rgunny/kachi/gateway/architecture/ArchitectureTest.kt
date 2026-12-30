package me.rgunny.kachi.gateway.architecture

import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/**
 * gateway의 배치 규칙(docs/패키지구조.md)을 검증하는 ArchUnit 테스트.
 */
@AnalyzeClasses(
    packages = ["me.rgunny.kachi.gateway"],
    importOptions = [ImportOption.DoNotIncludeTests::class, ImportOption.DoNotIncludeJars::class]
)
class ArchitectureTest {

    companion object {

        @ArchTest
        @JvmField
        val classes_reside_in_known_packages: ArchRule = classes()
            .should().resideInAnyPackage("me.rgunny.kachi.gateway", "..gateway.adapter..", "..gateway.config..")

        @ArchTest
        @JvmField
        val adapter_does_not_depend_on_config: ArchRule = noClasses()
            .that().resideInAPackage("..gateway.adapter..")
            .should().dependOnClassesThat()
            .resideInAPackage("..gateway.config..")

        @ArchTest
        @JvmField
        val configuration_properties_only_in_config: ArchRule = classes()
            .that().areAnnotatedWith("org.springframework.boot.context.properties.ConfigurationProperties")
            .should().resideInAPackage("..gateway.config..")
    }
}
