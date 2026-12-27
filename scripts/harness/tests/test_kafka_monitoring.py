"""Kafka의 장애 알람과 exporter가 서비스 설정과 같은지 확인하는 테스트."""

from __future__ import annotations

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
ALERT_RULES = ROOT / "infra/grafana/provisioning/alerting/alert-rules.yaml"
COMPOSE = ROOT / "infra/docker-compose.observability.yml"
E2E_OBSERVABILITY = ROOT / "e2e-test/src/test/kotlin/me/rgunny/kachi/e2e/support/KachiObservability.kt"


def service_settings() -> list[str]:
    return [path.read_text(encoding="utf-8") for path in ROOT.glob("*/src/main/resources/application.yaml")]


def running_consumer_groups() -> set[str]:
    """서비스의 기본 설정이 켜 둔 소비자의 그룹을 모으는 함수."""
    groups = set()
    for settings in service_settings():
        for match in re.finditer(r"(?m)^( +)group-id: ([\w-]+)$", settings):
            block = re.split(rf"(?m)^ {{0,{len(match[1]) - 1}}}\S.*$", settings[: match.start()])[-1]
            if f"\n{match[1]}enabled: false\n" not in block:
                groups.add(match[2])
    return groups


def rule_expression(uid: str) -> str:
    rule = ALERT_RULES.read_text(encoding="utf-8").split(f"- uid: {uid}\n", 1)[1]
    return re.search(r"expr: '(.+)'", rule)[1]


class KafkaMonitoringTests(unittest.TestCase):
    def test_absent_consumer_rule_covers_every_running_consumer_group(self):
        expr = rule_expression("kachi-consumer-absent")
        self.assertEqual(running_consumer_groups(), set(re.findall(r'"consumergroup", "([a-z-]+)"', expr)))

    def test_dlt_rule_matches_every_dlt_topic(self):
        pattern = re.search(r'topic=~"([^"]+)"', rule_expression("kachi-dlt-arrived"))[1]
        topics = [topic for settings in service_settings() for topic in re.findall(r"dlt:\n(?:\s*#.*\n)*\s+topic: ([\w.-]+)", settings)]
        self.assertTrue(topics)
        self.assertEqual([], [topic for topic in topics if not re.fullmatch(pattern, topic)])

    def test_e2e_runs_the_exporter_of_the_compose_file(self):
        service = COMPOSE.read_text(encoding="utf-8").split("\n  kafka-exporter:\n", 1)[1].split("depends_on:", 1)[0]
        options = [option for option in re.findall(r'- "(--[^"]+)"', service) if not option.startswith("--kafka.server=")]
        e2e = E2E_OBSERVABILITY.read_text(encoding="utf-8")
        self.assertTrue(options)
        self.assertEqual([], [value for value in [re.search(r"image: (\S+)", service)[1], *options] if f'"{value}"' not in e2e])


if __name__ == "__main__":
    unittest.main()
