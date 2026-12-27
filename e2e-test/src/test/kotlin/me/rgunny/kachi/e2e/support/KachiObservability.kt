package me.rgunny.kachi.e2e.support

import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Network
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.Transferable
import org.testcontainers.utility.MountableFile
import tools.jackson.databind.JsonNode
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path

/**
 * 저장소의 설정 파일로 띄운 Prometheus와 Grafana, Kafka의 지표를 내는 exporter.
 *
 * Prometheus 설정은 서비스 주소와 수집 간격만 바꾼다.
 */
class KachiObservability(network: Network, kafkaBootstrap: String, private val services: List<KachiServiceContainer>) : AutoCloseable {
    private val kafkaExporter: GenericContainer<*> = GenericContainer("danielqsj/kafka-exporter:v1.12.0")
        .withCommand("--kafka.server=$kafkaBootstrap", "--kafka.version=3.9.1", "--topic.exclude=^__.*", "--group.exclude=^console-consumer-.*")
        .withExposedPorts(KAFKA_EXPORTER_PORT)
        .withNetwork(network)
        .withNetworkAliases(KAFKA_EXPORTER_ALIAS)
        .waitingFor(Wait.forHttp("/healthz").forPort(KAFKA_EXPORTER_PORT).forStatusCode(200))

    private val prometheus: GenericContainer<*> = GenericContainer("prom/prometheus:v2.55.1")
        .withCopyToContainer(Transferable.of(prometheusConfig(services)), "/etc/prometheus/prometheus.yml")
        .withExposedPorts(PROMETHEUS_PORT)
        .withNetwork(network)
        .withNetworkAliases(PROMETHEUS_ALIAS)
        .waitingFor(Wait.forHttp("/-/ready").forPort(PROMETHEUS_PORT).forStatusCode(200))

    private val grafana: GenericContainer<*> = GenericContainer("grafana/grafana:11.4.0")
        .withCopyFileToContainer(MountableFile.forHostPath(infraPath("grafana/provisioning")), "/etc/grafana/provisioning")
        .withCopyFileToContainer(MountableFile.forHostPath(infraPath("grafana/dashboards")), "/var/lib/grafana/dashboards")
        .withEnv("GF_AUTH_ANONYMOUS_ENABLED", "true")
        .withEnv("GF_AUTH_ANONYMOUS_ORG_ROLE", "Admin")
        // 장애 알람이 테스트 밖으로 나가지 않는 주소(컨테이너 안의 닫힌 포트)
        .withEnv("GRAFANA_ALERT_SLACK_WEBHOOK_URL", "http://127.0.0.1:9/e2e")
        .withExposedPorts(GRAFANA_PORT)
        .withNetwork(network)
        .waitingFor(Wait.forHttp("/api/health").forPort(GRAFANA_PORT).forStatusCode(200))

    private val prometheusUrl: String
        get() = "http://${prometheus.host}:${prometheus.getMappedPort(PROMETHEUS_PORT)}"

    private val grafanaUrl: String
        get() = "http://${grafana.host}:${grafana.getMappedPort(GRAFANA_PORT)}"

    fun start() {
        kafkaExporter.start()
        prometheus.start()
        grafana.start()
    }

    /** Prometheus의 지금 시각(epoch 초)을 읽는 함수. */
    fun currentSeconds(http: JsonHttp): Double {
        return query(http, "vector(time())").single().path("value").path(1).asString().toDouble()
    }

    /** [seconds](epoch 초) 뒤에 지표를 읽어 내지 못한 서비스의 이름을 모으는 함수. */
    fun servicesNotScrapedSince(http: JsonHttp, seconds: Double): List<String> {
        val scraped = query(http, "timestamp(up) > ${seconds.toBigDecimal().toPlainString()} and up == 1")
            .map { it.path("metric").path("job").asString() }
        return services.map { it.module } - scraped.toSet()
    }

    /** [names] 가운데 Prometheus에 시계열이 하나도 없는 이름을 고르는 함수. */
    fun missingMetrics(http: JsonHttp, names: List<String>): List<String> {
        return names.filter { query(http, "count($it)").isEmpty() }
    }

    /** Prometheus에 저장된 모든 label의 값을 모으는 함수. */
    fun labelValues(http: JsonHttp): Set<String> {
        val names = http.get("$prometheusUrl/api/v1/labels").expect(200).data.asIterable().map { it.asString() }
        return names.flatMap { name ->
            http.get("$prometheusUrl/api/v1/label/$name/values").expect(200).data.asIterable().map { it.asString() }
        }.toSet()
    }

    fun dashboardFileUids(http: JsonHttp): List<String> {
        return Files.list(infraPath("grafana/dashboards")).use { files ->
            files.toList().map { http.jsonMapper.readTree(Files.readString(it)).path("uid").asString() }
        }
    }

    fun dashboardUids(http: JsonHttp): List<String> {
        return http.get("$grafanaUrl/api/search?type=dash-db").expect(200).json.asIterable().map { it.path("uid").asString() }
    }

    /** Grafana가 파일에서 만든 모든 화면의 조회식을 모으는 함수. */
    fun dashboardQueries(http: JsonHttp): List<DashboardQuery> {
        return dashboardUids(http).flatMap { uid ->
            val dashboard = http.get("$grafanaUrl/api/dashboards/uid/$uid").expect(200).json.path("dashboard")
            dashboard.path("panels").flatMap { panel ->
                panel.path("targets").asIterable().map { target ->
                    DashboardQuery(
                        panel = "${dashboard.path("title").asString()} / ${panel.path("title").asString()}",
                        expression = target.path("expr").asString()
                    )
                }
            }
        }
    }

    /** 조회식을 Grafana의 datasource로 Prometheus에 보내 시계열마다의 값을 읽는 함수. */
    fun values(http: JsonHttp, query: DashboardQuery): List<Double> {
        val expression = URLEncoder.encode(query.expression.replace("\$__rate_interval", "1m"), Charsets.UTF_8)
        val response = http.get("$grafanaUrl/api/datasources/proxy/uid/prometheus/api/v1/query?query=$expression")
        check(response.status == 200) { "$query: ${response.rawBody}" }
        return response.data.path("result").asIterable().map {
            it.path("value").path(1).asString().replace("Inf", "Infinity").toDouble()
        }
    }

    /** 장애 알람 규칙의 식을 Prometheus에 보내 나온 시계열을 모으는 함수. */
    fun alertRuleResult(http: JsonHttp, uid: String): List<JsonNode> {
        return query(http, expressionOf(provisionedRules(http).single { it.path("uid").asString() == uid }))
    }

    /** 장애 알람 규칙의 식이 0보다 큰 값을 낸 시계열의 label을 모으는 함수. */
    fun alertingLabels(http: JsonHttp, uid: String): List<Map<String, String>> {
        return alertRuleResult(http, uid)
            .filter { it.path("value").path(1).asString().toDouble() > 0 }
            .map { series -> series.path("metric").properties().associate { (name, value) -> name to value.asString() } }
    }

    fun alertRuleExpressions(http: JsonHttp): List<String> = provisionedRules(http).map(::expressionOf)

    /** 장애 알람 규칙마다 마지막 평가의 결과를 읽는 함수. */
    fun alertRules(http: JsonHttp): List<AlertRuleState> {
        val groups = http.get("$grafanaUrl/api/prometheus/grafana/api/v1/rules").expect(200).data.path("groups")
        return groups.flatMap { it.path("rules") }.map { rule ->
            AlertRuleState(
                title = rule.path("name").asString(),
                evaluated = !rule.path("lastEvaluation").asString().startsWith(NEVER_EVALUATED),
                health = rule.path("health").asString(),
                error = rule.path("lastError").asString("")
            )
        }
    }

    fun alertRuleFileUids(): List<String> {
        val rules = Files.readString(infraPath("grafana/provisioning/alerting/alert-rules.yaml"))
        return RULE_UID.findAll(rules).map { it.groupValues[1] }.toList()
    }

    fun alertRuleUids(http: JsonHttp): Set<String> {
        return provisionedRules(http).map { it.path("uid").asString() }.toSet()
    }

    /**
     * Grafana의 규칙을 Prometheus의 규칙으로 옮겨 promtool의 규칙 시험을 돌리는 함수.
     *
     * 조회 결과가 없거나 조회가 실패할 때의 상태(`noDataState`, `execErrState`)는 옮기지 않는다.
     */
    fun testAlertRules(http: JsonHttp, cases: List<AlertRuleCase>): String {
        val rules = provisionedRules(http).map(::prometheusRule)
        val ruleFile = mapOf("groups" to listOf(mapOf("name" to "kachi", "interval" to "1m", "rules" to rules)))
        val testFile = mapOf("rule_files" to listOf("rules.yml"), "evaluation_interval" to "1m", "tests" to cases.map(::promtoolTest))
        prometheus.copyFileToContainer(Transferable.of(http.jsonMapper.writeValueAsString(ruleFile)), "$RULE_TEST_DIRECTORY/rules.yml")
        prometheus.copyFileToContainer(Transferable.of(http.jsonMapper.writeValueAsString(testFile)), "$RULE_TEST_DIRECTORY/test.yml")
        val result = prometheus.execInContainer("promtool", "test", "rules", "$RULE_TEST_DIRECTORY/test.yml")
        return if (result.exitCode == 0) "" else result.stdout + result.stderr
    }

    override fun close() {
        grafana.stop()
        prometheus.stop()
        kafkaExporter.stop()
    }

    private fun provisionedRules(http: JsonHttp): List<JsonNode> {
        return http.get("$grafanaUrl/api/v1/provisioning/alert-rules").expect(200).json.toList()
    }

    private fun expressionOf(rule: JsonNode): String {
        return rule.path("data").path(0).path("model").path("expr").asString()
    }

    private fun query(http: JsonHttp, expression: String): List<JsonNode> {
        val encoded = URLEncoder.encode(expression, Charsets.UTF_8)
        return http.get("$prometheusUrl/api/v1/query?query=$encoded").expect(200).data.path("result").toList()
    }

    private fun prometheusRule(rule: JsonNode): Map<String, String> {
        val evaluator = rule.path("data").path(1).path("model").path("conditions").path(0).path("evaluator")
        val operator = mapOf("gt" to ">", "lt" to "<").getValue(evaluator.path("type").asString())
        return mapOf(
            "alert" to rule.path("uid").asString(),
            "expr" to "(${expressionOf(rule)}) $operator ${evaluator.path("params").path(0).asDouble()}",
            "for" to rule.path("for").asString()
        )
    }

    private fun promtoolTest(case: AlertRuleCase): Map<String, Any> {
        return mapOf(
            "name" to "${case.ruleUid} ${case.situation}",
            "interval" to "1m",
            "input_series" to case.series.map { (series, values) -> mapOf("series" to series, "values" to values) },
            "alert_rule_test" to listOf(
                mapOf(
                    "eval_time" to "${case.minute}m",
                    "alertname" to case.ruleUid,
                    "exp_alerts" to case.firing.map { mapOf("exp_labels" to it) }
                )
            )
        )
    }

    private companion object {
        /** datasource 파일의 주소에 든 이름. */
        const val PROMETHEUS_ALIAS = "prometheus"
        const val PROMETHEUS_PORT = 9090

        /** Prometheus 설정의 주소에 든 이름과 포트. */
        const val KAFKA_EXPORTER_ALIAS = "kafka-exporter"
        const val KAFKA_EXPORTER_PORT = 9308
        const val GRAFANA_PORT = 3000
        const val NEVER_EVALUATED = "0001-01-01"
        const val RULE_TEST_DIRECTORY = "/tmp/rule-test"

        val RULE_UID = Regex("""(?m)^ +- uid: (\S+)$""")
        const val INFRA_DIRECTORY_PROPERTY = "kachi.e2e.infra"

        fun infraPath(relative: String): Path {
            val root = System.getProperty(INFRA_DIRECTORY_PROPERTY)
                ?: error("시스템 프로퍼티 $INFRA_DIRECTORY_PROPERTY 가 없다. `./gradlew :e2e-test:e2eTest`로 실행한다.")
            return Path.of(root).resolve(relative)
        }

        fun prometheusConfig(services: List<KachiServiceContainer>): String {
            val original = Files.readString(infraPath("prometheus/prometheus.yml")).replace("15s", "5s")
            return services.fold(original) { config, service ->
                val hostAddress = "host.docker.internal:${service.port}\""
                check(hostAddress in config) { "Prometheus 설정에 ${service.module}이 없다" }
                config.replace(hostAddress, "${service.module}:${service.port}\"")
            }
        }
    }
}
