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
import kotlin.io.path.writeText

/** Flyway의 SQL 파일을 적용한 MySQL 컨테이너를 읽어 jOOQ 코드를 만드는 도구. */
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
        writeInstantBinding(packageName, output)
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
                    .withDatabase(databaseOf(mysql, packageName))
                    .withGenerate(Generate().withGlobalCatalogReferences(false).withGlobalSchemaReferences(false))
                    .withTarget(Target().withPackageName(packageName).withDirectory(output.toString()))
            )
    }

    private fun databaseOf(mysql: MySQLContainer, packageName: String): Database {
        return Database()
            .withName("org.jooq.meta.mysql.MySQLDatabase")
            .withInputSchema(mysql.databaseName)
            // 만든 코드에서 스키마 이름 제거(실행할 때의 데이터베이스는 접속 주소의 값)
            .withOutputSchemaToDefault(true)
            .withExcludes("flyway_schema_history")
            .withForcedTypes(UUID_TYPE, instantTypeOf(packageName))
    }

    private fun instantTypeOf(packageName: String): ForcedType {
        return ForcedType()
            .withUserType("java.time.Instant")
            .withBinding("$packageName.$INSTANT_BINDING")
            .withIncludeTypes("datetime\\(6\\)")
    }

    /**
     * `datetime(6)`과 `Instant`를 잇는 Binding 소스를 [packageName]에 만드는 함수.
     *
     * jOOQ의 기본 Binding은 값을 `Timestamp`로 넘기고, Connector/J는 그 값을 JVM 시간대에서 접속 시간대로 옮긴다.
     */
    private fun writeInstantBinding(packageName: String, output: Path) {
        val template = checkNotNull(javaClass.getResource("/$INSTANT_BINDING.java.template")).readText()
        output.resolve(packageName.replace('.', '/')).resolve("$INSTANT_BINDING.java")
            .writeText(template.replace("\${package}", packageName))
    }

    private companion object {
        const val MYSQL_IMAGE = "mysql:8.4"
        const val INSTANT_BINDING = "UtcInstantBinding"

        val UUID_TYPE: ForcedType = ForcedType()
            .withUserType("java.util.UUID")
            .withLambdaConverter(
                LambdaConverter()
                    .withFrom("bytes -> { var buffer = java.nio.ByteBuffer.wrap(bytes); return new java.util.UUID(buffer.getLong(), buffer.getLong()); }")
                    .withTo("uuid -> java.nio.ByteBuffer.allocate(16).putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits()).array()")
            )
            .withIncludeTypes("binary\\(16\\)")
    }
}
