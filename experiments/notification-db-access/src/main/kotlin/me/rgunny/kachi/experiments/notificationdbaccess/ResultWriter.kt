package me.rgunny.kachi.experiments.notificationdbaccess

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicBoolean
import tools.jackson.databind.json.JsonMapper

/** 실행 결과를 JSON 한 줄로 덧붙이는 기록기. */
class ResultWriter(private val output: Path) {

    private val mapper = JsonMapper.builder().build()
    private val written = AtomicBoolean()

    /** 실행마다 처음 부른 한 번만 쓰는 함수. */
    fun writeOnce(record: Map<String, Any?>) {
        if (!written.compareAndSet(false, true)) {
            return
        }
        Files.createDirectories(output.toAbsolutePath().parent)
        Files.writeString(
            output,
            mapper.writeValueAsString(record) + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }
}
