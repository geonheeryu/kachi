package me.rgunny.kachi.experiments.notificationdbaccess

import java.nio.file.Files
import java.nio.file.Path
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** JSON 줄 파일에서 조건마다 반복의 중앙값과 범위를 뽑는 표. */
object Report {

    private val METRICS = listOf(
        "처리량(건/s)" to "/notificationsPerSecond",
        "p50(ms)" to "/latencies/operation/p50Millis",
        "p95(ms)" to "/latencies/operation/p95Millis",
        "p99(ms)" to "/latencies/operation/p99Millis",
        "CPU(us/작업)" to "/cpuMicrosPerOperation",
        "최대 스레드" to "/usage/peakPlatformThreads",
        "최대 heap(MB)" to "/usage/peakHeapMegabytes",
        "GC 뒤 heap(MB)" to "/memory/liveHeapMegabytes",
        "RSS(MB)" to "/memory/residentMegabytes",
        "서버 문장/작업" to "/serverQuestionsPerOperation",
    )

    fun render(input: Path): String {
        val mapper = JsonMapper.builder().build()
        val runs = Files.readAllLines(input).filter { it.isNotBlank() }.map(mapper::readTree)
        val (cancels, loads) = runs.partition { it.text("/scenario") == Scenario.CANCEL.label }
        return buildString {
            if (loads.isNotEmpty()) {
                appendLine("셀은 유효한 실행의 중앙값이고 괄호는 최솟값과 최댓값이다.")
                appendLine()
                appendRow(listOf("조건", "방식", "설정", "유효/전체", "오류") + METRICS.map { it.first })
                appendRow(List(5 + METRICS.size) { "---" })
                byConditionAndVariant(loads).forEach { appendLoad(it) }
            }
            if (cancels.isNotEmpty()) {
                appendLine()
                appendRow(CANCEL_COLUMNS)
                appendRow(CANCEL_COLUMNS.map { "---" })
                byConditionAndVariant(cancels).forEach { appendCancel(it) }
            }
            appendViolations(runs)
        }
    }

    private fun StringBuilder.appendLoad(runs: List<JsonNode>) {
        val valid = runs.filter { it.text("/status") == "ok" }
        val errors = runs.sumOf { it.sumOf("/errors") }
        val metrics = METRICS.map { (_, path) -> spreadOf(valid, path) }
        appendRow(listOf(conditionOf(runs.first()), runs.first().text("/variant"), setupOf(runs.first()), "${valid.size}/${runs.size}", "$errors") + metrics)
    }

    private fun StringBuilder.appendCancel(runs: List<JsonNode>) {
        val measured = runs.filter { it.text("/status") in setOf("ok", "symptom") }
        appendRow(
            listOf(
                conditionOf(runs.first()),
                runs.first().text("/variant"),
                setupOf(runs.first()),
                "${runs.count { it.text("/status") == "symptom" }}/${runs.size}",
                "${runs.size - measured.size}",
                "${measured.sumOf { it.at("/cancelled").asLong(0) }}",
                "${measured.sumOf { it.at("/leakedConnections").asLong(0) }}",
                "${measured.sumOf { it.at("/openInnodbTransactions").asLong(0) }}",
                "${measured.sumOf { it.at("/activeTransactions").asLong(0) }}",
                "${measured.sumOf { it.at("/probe/expected").asLong(0) - it.at("/probe/completed").asLong(0) }}",
                "${measured.sumOf { it.sumOf("/commitsUnseenByCaller") }}",
                "${measured.sumOf { it.at("/consistency/histories").path("AUDIT>AUDIT").asLong(0) }}",
                spreadOf(measured, "/latencies/cancelToFinish/p50Millis"),
                spreadOf(measured, "/latencies/cancelToFinish/p99Millis"),
                spreadOf(measured, "/settleMillis"),
            ),
        )
    }

    private fun StringBuilder.appendViolations(runs: List<JsonNode>) {
        val broken = runs.filter { !it.at("/consistency/violations").isEmpty }
        appendLine()
        appendLine("상태와 이력이 어긋난 실행: ${broken.size}/${runs.size}")
        broken.forEach { run ->
            val violations = run.at("/consistency/violations").values().joinToString(", ") { it.stringValue() }
            appendLine("- `${run.text("/runId")}` ${conditionOf(run)} ${run.text("/variant")}: $violations")
        }
    }

    private fun byConditionAndVariant(runs: List<JsonNode>): Collection<List<JsonNode>> =
        runs.groupBy { "${conditionOf(it)} ${it.text("/variant")} ${setupOf(it)}" }.toSortedMap().values

    private fun setupOf(run: JsonNode): String {
        val client = if (run.text("/variant") == Variant.R2DBC.label) {
            "r2dbc-mysql ${run.text("/environment/r2dbcMysql")}"
        } else {
            "autoCommit=${run.at("/parameters/hikariAutoCommit").asBoolean()}"
        }
        return "$client, ${run.text("/environment/mysqlStorage")}"
    }

    private fun conditionOf(run: JsonNode): String {
        val scenario = listOfNotNull(run.text("/scenario"), run.text("/cancelKind").ifEmpty { null }).joinToString("-")
        val concurrency = run.at("/parameters/concurrency").asInt().toString().padStart(4)
        val connections = run.at("/parameters/connections").asInt().toString().padStart(3)
        val caller = if (run.text("/parameters/caller") == Caller.LISTENER.label) "listener thread" else "코루틴"
        return "$scenario $caller $concurrency 커넥션 $connections"
    }

    private fun spreadOf(runs: List<JsonNode>, path: String): String {
        val values = runs.map { it.at(path) }.filter { it.isNumber }.map { it.asDouble() }.sorted()
        if (values.isEmpty()) {
            return "-"
        }
        val middle = values.size / 2
        val median = if (values.size % 2 == 1) values[middle] else (values[middle - 1] + values[middle]) / 2
        return "%.2f (%.2f, %.2f)".format(median, values.first(), values.last())
    }

    private fun StringBuilder.appendRow(cells: List<String>) {
        appendLine(cells.joinToString(" | ", "| ", " |"))
    }

    private fun JsonNode.text(path: String): String = at(path).let { if (it.isString) it.stringValue() else "" }

    private fun JsonNode.sumOf(path: String): Long = at(path).values().sumOf { it.asLong() }

    private val CANCEL_COLUMNS = listOf(
        "조건", "방식", "설정", "증상/전체", "무효", "취소 수", "안 돌아온 커넥션", "열린 InnoDB 트랜잭션", "끝나지 않은 트랜잭션",
        "실패한 확인 쿼리", "호출자가 모르는 commit", "catch가 남긴 이력", "취소 지연 p50(ms)", "취소 지연 p99(ms)", "반환 대기(ms)",
    )
}
