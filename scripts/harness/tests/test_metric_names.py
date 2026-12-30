"""화면과 장애 알람이 쓰는 지표가 문서의 표와 코드의 계약에 있는지 확인하는 테스트."""

from __future__ import annotations

import itertools
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
DOC = ROOT / "docs/모니터링.md"
DASHBOARDS = ROOT / "infra/grafana/dashboards"
ALERT_RULES = ROOT / "infra/grafana/provisioning/alerting/alert-rules.yaml"
# 문서의 표에 적는 지표의 이름(프레임워크가 내는 지표는 `DashboardE2ETest`가 확인)
DOCUMENTED = r"(?:(?:kachi|te|grpc|collection|kafka_(?:consumergroup|topic)|mongodb_ss|mysql|redis)_\w+|mongodb_up)"
RETENTION_SECONDS = 15 * 24 * 3600
UNIT_SECONDS = {"s": 1, "m": 60, "h": 3600, "d": 86400}

# 지표마다 결과 값을 정하는 계약의 상수(`_`로 끝나면 상수의 앞부분, 아니면 object의 이름)
RESULT_CONSTANTS = {
    "kachi.ai.llm.call": "CALL_",
    "kachi.ai.story.articles": "ARTICLES_",
    "kachi.ai.story.summary": "SUMMARY_",
    "kachi.ai.story.summary.run": "RUN_",
    "kachi.collector.articles": "ARTICLES_",
    "kachi.collector.provider.call": "CALL_",
    "kachi.collector.run": "RUN_",
    "kachi.notification.dispatch": "Dispatch",
    "kachi.notification.outbox.publish": "OutboxPublish",
    "kachi.notification.outbox.publish.duration": "OutboxPublishTick",
    "kachi.notification.processing.recovery": "ProcessingRecovery",
    "kachi.notification.processing.recovery.duration": "ProcessingRecoveryTick",
    "kachi.notification.request": "Request",
    "kachi.notification.routing": "Results",
    "kachi.notification.sender": "Sender",
    "kachi.story.assembly": "ASSEMBLY_",
    "kachi.story.inference.call": "CALL_",
}


def contract_sources() -> list[str]:
    paths = sorted(ROOT.glob("*/src/main/**/*MetricContract.kt"))
    return [path.read_text(encoding="utf-8") for path in paths]


def documented_metrics() -> dict[str, str]:
    """문서의 지표 표에서 이름과 종류를 읽는 함수. `.duration`처럼 줄인 이름은 앞 이름에 이어 붙인다."""
    section = DOC.read_text(encoding="utf-8").split("\n## 지표\n", 1)[1].split("\n## ", 1)[0]
    metrics: dict[str, str] = {}
    for line in section.splitlines():
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        names = re.findall(r"`([^`]+)`", cells[0]) if line.startswith("| `") else []
        kinds = [kind.strip() for kind in cells[1].split(",")] if names else []
        for index, name in enumerate(names):
            full = names[0] + name if name.startswith(".") else name
            metrics[full] = kinds[min(index, len(kinds) - 1)]
    return metrics


def exposed_names(name: str, kind: str) -> set[str]:
    """Micrometer 이름과 종류로 Prometheus에 나오는 이름을 만드는 함수."""
    base = name.replace(".", "_")
    if not name.startswith("kachi."):
        return {f"{base}_{suffix}" for suffix in ("bucket", "sum", "count")} if kind == "Histogram" else {base}
    if kind == "Counter":
        return {f"{base}_total"}
    if kind == "Gauge":
        return {f"{base}_seconds" if name.endswith((".age", ".timestamp")) else base}
    if kind == "DistributionSummary":
        return {f"{base}_{suffix}" for suffix in ("sum", "count", "max")}
    suffixes = ("sum", "count", "max") + (("bucket",) if kind == "Timer(bucket)" else ())
    return {f"{base}_seconds_{suffix}" for suffix in suffixes}


def panel_queries() -> list[tuple[str, str, dict]]:
    """화면마다 (위치, 조회식, 패널)을 모으는 함수."""
    queries = []
    for path in sorted(DASHBOARDS.glob("*.json")):
        for panel in json.loads(path.read_text(encoding="utf-8"))["panels"]:
            for target in panel.get("targets", []):
                queries.append((f"{path.name} {panel['title']}", target["expr"], panel))
    return queries


def alert_queries() -> list[tuple[str, str]]:
    text = ALERT_RULES.read_text(encoding="utf-8")
    titles = re.findall(r"^ +title: (.+)$", text, re.M)
    exprs = re.findall(r"^ +expr: '(.+)'$", text, re.M)
    assert len(titles) == len(exprs), "알람 규칙마다 한 줄짜리 expr 하나"
    return list(zip(titles, exprs))


def result_values(source: str, constants: str | None) -> set[str]:
    """계약에서 결과 값을 정하는 상수의 값을 읽는 함수."""
    if constants is None:
        return set()
    if constants.endswith("_"):
        return set(re.findall(rf'const val {constants}\w+ = "([a-z_]+)"', source))
    body = re.search(rf"object {constants} \{{(.*?)\n\s*\}}", source, re.S)
    return set(re.findall(r'const val \w+ = "([a-z_]+)"', body[1])) if body else set()


def expand(pattern: str) -> list[str]:
    """`a_(b|c)_d`를 값마다 푸는 함수."""
    parts = [part.split("|") for part in re.split(r"[()]", pattern)]
    if "(" not in pattern:
        return pattern.split("|")
    return ["".join(choice) for choice in itertools.product(*parts)]


def used_names(expr: str) -> list[tuple[str, bool]]:
    """조회식이 쓰는 이름과 정규식 여부를 모으는 함수."""
    names = []
    for pattern in re.findall(r'__name__=~"([^"]+)"', expr):
        if ".+" not in pattern:
            names += [(name, False) for name in expand(pattern) if re.fullmatch(DOCUMENTED, name)]
        elif re.match(r"(?:kachi|te|grpc)_", pattern):
            names.append((pattern, True))
    bare = re.sub(r'"[^"]*"', '""', expr)
    return names + [(name, False) for name in re.findall(rf"\b{DOCUMENTED}", bare)]


class MetricNamesTests(unittest.TestCase):
    def setUp(self):
        self.documented = documented_metrics()
        self.queries = [(where, expr) for where, expr, _ in panel_queries()] + alert_queries()

    def test_document_lists_every_metric_in_the_contracts(self):
        in_code = {name for source in contract_sources() for name in re.findall(r'"(kachi\.[a-z.]+)"', source)}
        in_document = {name for name in self.documented if name.startswith("kachi.")}
        self.assertEqual(in_code, in_document)

    def test_dashboards_and_alerts_use_documented_metrics(self):
        exposed = {name for metric, kind in self.documented.items() for name in exposed_names(metric, kind)}
        unknown = [
            f"{where}: {name}"
            for where, expr in self.queries
            for name, is_pattern in used_names(expr)
            if not (any(re.fullmatch(name, one) for one in exposed) if is_pattern else name in exposed)
        ]
        self.assertEqual([], unknown)

    def test_result_values_exist_in_the_contract_of_the_metric(self):
        allowed = {
            exposed: result_values(source, RESULT_CONSTANTS.get(metric, RESULT_CONSTANTS.get(metric.removesuffix(".duration"))))
            for source in contract_sources()
            for metric in re.findall(r'"(kachi\.[a-z.]+)"', source)
            if metric in self.documented
            for exposed in exposed_names(metric, self.documented[metric])
        }
        unknown = [
            f"{where}: {name} {value}, 계약의 값 {sorted(allowed.get(name, set()))}"
            for where, expr in self.queries
            for name, selector in re.findall(r"(kachi_\w+)\{([^}]*)\}", expr)
            for matched in re.findall(r'\bresult(?:=|!=|=~|!~)"([^"]+)"', selector)
            for value in matched.split("|")
            if value not in allowed.get(name, set())
        ]
        self.assertEqual([], unknown)

    def test_panels_draw_the_whole_retention_without_skipping_a_window(self):
        skipped = []
        for where, expr, panel in panel_queries():
            if panel["type"] != "timeseries":
                continue
            function = r"histogram_quantile|increase" if "histogram_quantile" in expr else r"increase"
            # 새 시계열을 가리는 `[2m] offset 10m`은 그리는 구간이 아님
            windows = re.findall(rf"\b(?:{function})\([^\[]*\[(\d+)([smhd])\](?! offset)", expr)
            seconds = [int(count) * UNIT_SECONDS[unit] for count, unit in windows]
            if seconds and min(seconds) < 86400 and panel.get("maxDataPoints", 0) * min(seconds) < RETENTION_SECONDS:
                skipped.append(f"{where}: {min(seconds)}초 구간, maxDataPoints {panel.get('maxDataPoints')}")
        self.assertEqual([], skipped)


if __name__ == "__main__":
    unittest.main()
