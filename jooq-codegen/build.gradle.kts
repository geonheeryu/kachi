plugins {
    kotlin("jvm")

    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

description = "Flyway의 SQL 파일로 jOOQ 코드를 만드는 빌드 도구"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation("org.jooq:jooq-codegen")
    implementation("org.flywaydb:flyway-core")
    implementation("org.testcontainers:testcontainers-mysql")
    runtimeOnly("org.flywaydb:flyway-mysql")
    runtimeOnly("com.mysql:mysql-connector-j")
    runtimeOnly("ch.qos.logback:logback-classic")

    // Test
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.3.0")
}

// 다른 모듈의 generateJooq task가 클래스로 실행하는 도구(배포할 jar 없음)
tasks.bootJar { enabled = false }

tasks.withType<Test> {
    useJUnitPlatform()
}
