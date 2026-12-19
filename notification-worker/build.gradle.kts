plugins {
    kotlin("jvm")
    kotlin("plugin.spring")

    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

description = "알림 Kafka consumer 및 채널 발송 worker"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(project(":notification-contract"))
    implementation(project(":notification-core"))

    // Kotlin
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")

    // Spring
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-data-mongodb-reactive")
    implementation("org.springframework.boot:spring-boot-starter-data-redis-reactive")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("tools.jackson.module:jackson-module-kotlin")

    // Messaging
    implementation("org.springframework.boot:spring-boot-starter-kafka")

    // Resilience
    implementation("io.github.resilience4j:resilience4j-reactor:2.3.0")

    // UUID v7
    implementation("com.github.f4b6a3:uuid-creator:5.3.7")

    // Test
    testImplementation("org.springframework.boot:spring-boot-webflux-test")
    testImplementation("org.springframework.boot:spring-boot-data-mongodb-test")
    testImplementation("org.springframework.boot:spring-boot-data-redis-test")
    testImplementation("org.springframework.boot:spring-boot-starter-kafka-test")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.3.0")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("io.projectreactor:reactor-test")

    // TestContainers
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-mongodb")
    testImplementation("org.testcontainers:testcontainers-kafka")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// 실제 vendor로 메시지를 보내는 테스트는 src/realTest에 둔다. test·check에 끼지 않는다.
// 실행: ./gradlew :notification-worker:realTest
testing {
    suites {
        val realTest by registering(JvmTestSuite::class) {
            dependencies {
                implementation(project())
                implementation(sourceSets.test.get().output)
            }
            targets.all {
                testTask.configure {
                    description = "Slack·Discord·Telegram으로 테스트 메시지를 실제로 보내 발송 계약을 확인한다."
                    outputs.upToDateWhen { false }
                    testLogging {
                        events("passed", "failed", "skipped")
                    }
                }
            }
        }
    }
}

// 스위트는 main의 implementation 의존성을 물려받지 않는다. test와 같은 classpath로 맞춘다.
configurations {
    named("realTestImplementation") { extendsFrom(configurations.testImplementation.get()) }
    named("realTestRuntimeOnly") { extendsFrom(configurations.testRuntimeOnly.get()) }
}
