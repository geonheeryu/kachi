package me.rgunny.kachi.jooq.codegen

import org.flywaydb.core.Flyway
import org.jooq.codegen.GenerationTool
import org.jooq.meta.jaxb.Configuration
import org.jooq.meta.jaxb.Database
import org.jooq.meta.jaxb.ForcedType
import org.jooq.meta.jaxb.Generate
import org.jooq.meta.jaxb.Generator
import org.jooq.meta.jaxb.Jdbc
import org.jooq.meta.jaxb.LambdaConverter
import org.jooq.meta.jaxb.Target
import org.testcontainers.mysql.MySQLContainer
import java.nio.file.Path

/**
 * Flyway의 SQL 파일을 적용한 MySQL 컨테이너를 읽어 jOOQ 코드를 만드는 도구.
 *
 * `binary(16)` 컬럼은 `UUID`, `datetime(6)` 컬럼은 UTC의 `Instant`로 만든다.
 */
class JooqCodeGenerator {

    fun generate(migrations: Path, packageName: String, output: Path) {
        MySQLContainer(MYSQL_IMAGE).use { mysql ->
            mysql.start()
            Flyway.configure()
                .dataSource(mysql.jdbcUrl, mysql.username, mysql.password)
                .locations("filesystem:$migrations")
                .failOnMissingLocations(true)
                .load()
                .migrate()

            GenerationTool.generate(configurationOf(mysql, packageName, output))
        }
    }

    private fun configurationOf(mysql: MySQLContainer, packageName: String, output: Path): Configuration {
        return Configuration()
            .withJdbc(
                Jdbc()
                    .withDriver(mysql.driverClassName)
                    .withUrl(mysql.jdbcUrl)
                    .withUser(mysql.username)
                    .withPassword(mysql.password)
            )
            .withGenerator(
                Generator()
                    .withDatabase(databaseOf(mysql))
                    .withGenerate(Generate().withGlobalCatalogReferences(false).withGlobalSchemaReferences(false))
                    .withTarget(Target().withPackageName(packageName).withDirectory(output.toString()))
            )
    }

    private fun databaseOf(mysql: MySQLContainer): Database {
        return Database()
            .withName("org.jooq.meta.mysql.MySQLDatabase")
            .withInputSchema(mysql.databaseName)
            // 실행할 때의 데이터베이스는 접속 주소가 정하므로 코드에 스키마 이름을 남기지 않음
            .withOutputSchemaToDefault(true)
            .withExcludes("flyway_schema_history")
            .withForcedTypes(UUID_TYPE, INSTANT_TYPE)
    }

    private companion object {
        // 로컬 compose, e2e와 같은 버전
        const val MYSQL_IMAGE = "mysql:8.4"

        val UUID_TYPE: ForcedType = ForcedType()
            .withUserType("java.util.UUID")
            .withLambdaConverter(
                LambdaConverter()
                    .withFrom("bytes -> { var buffer = java.nio.ByteBuffer.wrap(bytes); return new java.util.UUID(buffer.getLong(), buffer.getLong()); }")
                    .withTo("uuid -> java.nio.ByteBuffer.allocate(16).putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits()).array()")
            )
            .withIncludeTypes("binary\\(16\\)")

        val INSTANT_TYPE: ForcedType = ForcedType()
            .withUserType("java.time.Instant")
            .withLambdaConverter(
                LambdaConverter()
                    .withFrom("dateTime -> dateTime.toInstant(java.time.ZoneOffset.UTC)")
                    .withTo("instant -> java.time.LocalDateTime.ofInstant(instant, java.time.ZoneOffset.UTC)")
            )
            .withIncludeTypes("datetime\\(6\\)")
    }
}
