plugins {
    kotlin("jvm") version "2.2.21"
    application
}

group = "me.rgunny.kachi.experiments"
version = "0.0.1"

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.0.6"))

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")

    implementation("org.springframework:spring-r2dbc")
    implementation("io.r2dbc:r2dbc-pool")
    implementation("io.asyncer:r2dbc-mysql")

    implementation("org.springframework:spring-jdbc")
    implementation("com.zaxxer:HikariCP")
    implementation("com.mysql:mysql-connector-j")

    implementation("tools.jackson.core:jackson-databind")
    runtimeOnly("ch.qos.logback:logback-classic")
}

// BOM이 정한 r2dbc-mysql 대신 다른 버전을 잴 때 쓰는 속성(-Pr2dbcMysqlVersion=1.4.3)
providers.gradleProperty("r2dbcMysqlVersion").orNull?.let { requested ->
    configurations.all {
        resolutionStrategy.force("io.asyncer:r2dbc-mysql:$requested")
    }
}

application {
    mainClass.set("me.rgunny.kachi.experiments.notificationdbaccess.MainKt")
    applicationDefaultJvmArgs = listOf("-Xms512m", "-Xmx512m", "-XX:+UseG1GC")
}
