package me.rgunny.kachi.experiments.notificationdbaccess

import java.nio.file.Path

/** 실행 한 번의 조건. */
data class Settings(
    val runId: String,
    val round: Int,
    val variant: Variant,
    val scenario: Scenario,
    val cancelKind: CancelKind?,
    val caller: Caller,
    val concurrency: Int,
    val connections: Int,
    val warmupSeconds: Int,
    val measureSeconds: Int,
    val holdMillis: Long,
    val batchSize: Int,
    /** 작업 시작부터 취소까지의 시간을 고르게 뽑는 구간의 길이. */
    val cancelWindowMicros: Long,
    val rows: Int,
    val hikariAutoCommit: Boolean,
    /** 풀에서 커넥션을 기다리는 제한 시간(0이면 제한 없음). */
    val acquireTimeoutMillis: Long,
    val deadlineSeconds: Int,
    val output: Path,
) {
    init {
        require(concurrency > 0 && connections > 0) { "concurrency and connections must be positive" }
        require(warmupSeconds >= 0 && measureSeconds > 0) { "measure-seconds must be positive" }
        require(batchSize > 0 && rows > 0) { "batch-size and rows must be positive" }
        require(holdMillis >= 0 && cancelWindowMicros > 0) { "hold-millis must not be negative and cancel-window-micros must be positive" }
        require((scenario == Scenario.CANCEL) == (cancelKind != null)) { "cancel-kind is required only for the cancel scenario" }
        require(scenario != Scenario.CANCEL || rows > CancelRun.RESERVED_ROWS) { "the cancel scenario needs more than ${CancelRun.RESERVED_ROWS} rows" }
        require(scenario != Scenario.CANCEL || caller == Caller.COROUTINE) { "the cancel scenario runs only with the coroutine caller" }
    }

    companion object {

        fun parse(args: List<String>): Settings {
            require(args.size % 2 == 0) { "options must be --name value pairs" }
            val options = args.chunked(2).associate { (name, value) ->
                require(name.startsWith("--")) { "unexpected option: $name" }
                name.removePrefix("--") to value
            }
            val unknown = options.keys - NAMES
            require(unknown.isEmpty()) { "unknown options: $unknown" }

            val scenario = options.getValue("scenario").let { label -> Scenario.entries.first { it.label == label } }
            val cancelKind = options["cancel-kind"]?.let { label -> CancelKind.entries.first { it.label == label } }
            val warmupSeconds = options["warmup-seconds"]?.toInt() ?: 10
            val measureSeconds = options["measure-seconds"]?.toInt() ?: 20
            return Settings(
                runId = options.getValue("run-id"),
                round = options["round"]?.toInt() ?: 1,
                variant = options.getValue("variant").let { label -> Variant.entries.first { it.label == label } },
                scenario = scenario,
                cancelKind = cancelKind,
                caller = options["caller"]?.let { label -> Caller.entries.first { it.label == label } } ?: Caller.COROUTINE,
                concurrency = options["concurrency"]?.toInt() ?: 32,
                connections = options["connections"]?.toInt() ?: 10,
                warmupSeconds = warmupSeconds,
                measureSeconds = measureSeconds,
                holdMillis = if (scenario == Scenario.HOLD) options["hold-millis"]?.toLong() ?: 300 else 0,
                batchSize = options["batch-size"]?.toInt() ?: 50,
                cancelWindowMicros = options["cancel-window-micros"]?.toLong() ?: cancelKind?.defaultWindowMicros ?: 1,
                rows = options["rows"]?.toInt() ?: (rowsPerSecond(scenario) * (warmupSeconds + measureSeconds)),
                hikariAutoCommit = options["hikari-auto-commit"]?.toBooleanStrict() ?: false,
                acquireTimeoutMillis = options["acquire-timeout-millis"]?.toLong() ?: 30_000,
                deadlineSeconds = options["deadline-seconds"]?.toInt() ?: 60,
                output = Path.of(options.getValue("output")),
            )
        }

        private fun rowsPerSecond(scenario: Scenario): Int = when (scenario) {
            Scenario.DISPATCH -> 8_000
            Scenario.HOLD -> 4_000
            Scenario.BATCH -> 45_000
            Scenario.READ -> 4_000
            Scenario.CANCEL -> 10_000
        }

        private val NAMES = setOf(
            "run-id", "round", "variant", "scenario", "cancel-kind", "caller", "concurrency", "connections",
            "warmup-seconds", "measure-seconds", "hold-millis", "batch-size", "cancel-window-micros", "rows",
            "hikari-auto-commit", "acquire-timeout-millis", "deadline-seconds", "output",
        )
    }
}
