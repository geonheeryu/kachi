package me.rgunny.kachi.e2e.support

/** 이름을 나열해 고르는 선택(예: `__name__=~"up|process_uptime_seconds"`). */
private val NAME_SELECTOR = Regex("""__name__=~"([\w|]+)"""")

private val STRING = Regex(""""[^"]*"""")

/** 식에서 label 선택, 구간, label 목록. */
private val NOT_A_METRIC = Regex("""\{[^}]*}|\[[^]]*]|\b(by|without|on|ignoring|group_left|group_right)\s*\([^)]*\)""")

/** 함수 이름이 아닌 식별자. */
private val IDENTIFIER = Regex("""\b[a-zA-Z_][a-zA-Z0-9_]*\b(?!\s*\()""")

private val KEYWORDS = setOf("and", "or", "unless", "offset", "bool")

/** PromQL 식이 쓰는 지표의 이름을 모으는 함수. */
fun promqlMetricNames(expression: String): Set<String> {
    val selected = NAME_SELECTOR.findAll(expression).flatMap { it.groupValues[1].split("|") }
    val withoutLabels = NOT_A_METRIC.replace(STRING.replace(expression, ""), " ")
    val written = IDENTIFIER.findAll(withoutLabels).map { it.value }.filterNot { it in KEYWORDS }
    return (selected + written).toSet()
}
