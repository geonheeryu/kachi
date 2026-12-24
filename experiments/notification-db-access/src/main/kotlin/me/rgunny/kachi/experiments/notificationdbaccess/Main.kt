package me.rgunny.kachi.experiments.notificationdbaccess

import java.nio.file.Path
import java.sql.DriverManager
import java.time.Instant
import java.util.Properties
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking

private const val POOL_CLOSE_TIMEOUT_SECONDS = 5L
private const val PREPARE_TIMEOUT_SECONDS = 120

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "run" -> run(Settings.parse(args.drop(1)))
        "report" -> print(Report.render(Path.of(args[1])))
        else -> error("usage: run --run-id ID --variant V --scenario S --output FILE [options] | report FILE")
    }
    // 닫히지 않은 커넥션이 JVM 종료를 막지 않게 하는 종료
    exitProcess(0)
}

private fun run(settings: Settings) {
    require(Runtime.version().feature() == 21) { "Java 21 is required but was ${Runtime.version()}" }
    val writer = ResultWriter(settings.output)
    val base = mapOf(
        "runId" to settings.runId,
        "round" to settings.round,
        "startedAt" to Instant.now().toString(),
        "variant" to settings.variant.label,
        "scenario" to settings.scenario.label,
        "cancelKind" to settings.cancelKind?.label,
        "parameters" to parametersOf(settings),
        "environment" to clientEnvironment(),
    )
    startDeadline(PREPARE_TIMEOUT_SECONDS + settings.deadlineSeconds, settings, writer, base)
    try {
        val record = base + measure(settings) { startDeadline(settings.deadlineSeconds, settings, writer, base) }
        writer.writeOnce(record)
        println("${settings.runId} ${settings.variant.label} ${settings.scenario.label} ${settings.cancelKind?.label ?: ""} ${record["status"]}")
    } catch (e: Exception) {
        writer.writeOnce(base + mapOf("status" to "failed", "failure" to e.toString()))
        throw e
    }
}

private fun measure(settings: Settings, onPrepared: () -> Unit): Map<String, Any?> {
    val target = DatabaseTarget.fromEnvironment()
    return AdminDatabase(target).use { admin ->
        admin.prepare(settings.scenario, settings.rows)
        admin.primeAuthenticationCache()
        val environment = environmentOf(admin)
        onPrepared()

        val store = when (settings.variant) {
            Variant.R2DBC -> R2dbcNotificationStore(target, settings)
            Variant.JDBC_PLATFORM -> JdbcNotificationStore.onPlatformThreads(target, settings)
            Variant.JDBC_VIRTUAL -> JdbcNotificationStore.onVirtualThreads(target, settings)
        }
        val session = runBlocking {
            mapOf("description" to store.describeSession(), "responseThreads" to store.findResponseThreads().size)
        }
        val result = when (settings.scenario) {
            Scenario.CANCEL -> CancelRun(settings, store, admin).execute()
            else -> ThroughputRun(settings, store, admin).execute()
        }
        val memory = mapOf(
            "liveHeapMegabytes" to UsageMeter.findLiveHeapMegabytes(),
            "residentMegabytes" to UsageMeter.findResidentMegabytes(),
        )
        val closed = store.close(POOL_CLOSE_TIMEOUT_SECONDS)
        result + mapOf("memory" to memory, "poolClosed" to closed, "session" to session, "environment" to environment)
    }
}

/**
 * 제한 시간이 지나면 기록을 남기고 프로세스를 끝내는 함수.
 *
 * 돌아오지 않는 커넥션을 기다리다 다음 실행까지 막히는 것을 막는다.
 */
private fun startDeadline(seconds: Int, settings: Settings, writer: ResultWriter, base: Map<String, Any?>) {
    Thread.ofPlatform().daemon().name("deadline").start {
        Thread.sleep(seconds * 1_000L)
        writer.writeOnce(base + mapOf("status" to "deadline"))
        System.err.println("${settings.runId} exceeded ${seconds}s")
        Runtime.getRuntime().halt(3)
    }
}

private fun parametersOf(settings: Settings): Map<String, Any?> = mapOf(
    "caller" to settings.caller.label,
    "concurrency" to settings.concurrency,
    "connections" to settings.connections,
    "warmupSeconds" to settings.warmupSeconds,
    "measureSeconds" to settings.measureSeconds,
    "holdMillis" to settings.holdMillis,
    "batchSize" to settings.batchSize.takeIf { settings.scenario == Scenario.BATCH },
    "cancelWindowMicros" to settings.cancelWindowMicros.takeIf { settings.scenario == Scenario.CANCEL },
    "rows" to settings.rows,
    "hikariAutoCommit" to settings.hikariAutoCommit,
    "acquireTimeoutMillis" to settings.acquireTimeoutMillis,
)

private fun environmentOf(admin: AdminDatabase): Map<String, Any?> = clientEnvironment() + mapOf(
    "loadAverage" to UsageMeter.findLoadAverage(),
    "mysql" to admin.findServerVersion(),
)

private fun clientEnvironment(): Map<String, Any?> = mapOf(
    "java" to System.getProperty("java.vm.version"),
    "os" to "${System.getProperty("os.name")} ${System.getProperty("os.arch")}",
    "processors" to Runtime.getRuntime().availableProcessors(),
    "mysqlStorage" to System.getenv("DB_ACCESS_STORAGE"),
    "r2dbcMysql" to r2dbcMysqlVersion(),
    "connectorJ" to DriverManager.getDriver("jdbc:mysql://localhost/").let { "${it.majorVersion}.${it.minorVersion}" },
)

private fun r2dbcMysqlVersion(): String? =
    Settings::class.java.getResourceAsStream("/META-INF/maven/io.asyncer/r2dbc-mysql/pom.properties")
        ?.use { Properties().apply { load(it) }.getProperty("version") }
