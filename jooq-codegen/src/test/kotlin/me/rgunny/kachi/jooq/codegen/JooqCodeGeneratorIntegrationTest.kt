package me.rgunny.kachi.jooq.codegen

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class JooqCodeGeneratorIntegrationTest {
    @TempDir
    lateinit var directory: Path

    @Test
    @DisplayName("SQL 파일의 테이블만 스키마 이름 없이 만들고 binary(16)은 UUID, datetime(6)은 Instant로 만든다")
    fun generateFromMigrations() {
        val migrations = directory.resolve("migration").createDirectories()
        val output = directory.resolve("generated").createDirectories()
        migrations.resolve("V1__create_samples.sql").writeText(
            "create table samples (id binary(16) not null, digest binary(32) not null, primary key (id));"
        )
        migrations.resolve("V2__add_created_at.sql").writeText(
            "alter table samples add column created_at datetime(6) not null;"
        )

        JooqCodeGenerator().generate(migrations, "sample.jooq", output)

        val tables = output.resolve("sample/jooq/tables")
        assertEquals(listOf("Samples.java"), javaFilesIn(tables))
        val samples = tables.resolve("Samples.java").readText()
        assertContains(samples, "TableField<SamplesRecord, UUID> ID ")
        assertContains(samples, "TableField<SamplesRecord, byte[]> DIGEST ")
        assertContains(samples, "TableField<SamplesRecord, Instant> CREATED_AT ")
        assertFalse(output.resolve("sample/jooq/DefaultSchema.java").readText().contains("\"test\""))
    }

    private fun javaFilesIn(path: Path): List<String> {
        return Files.list(path).use { files -> files.filter { it.extension == "java" }.map { it.name }.toList() }
    }
}
