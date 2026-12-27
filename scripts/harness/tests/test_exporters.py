"""e2e의 exporter와 계정이 compose 파일과 같고, exporter의 비밀번호가 없으면 띄우지 않는지 확인하는 테스트."""

from __future__ import annotations

import os
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
COMPOSE = ROOT / "infra/docker-compose.observability.yml"
E2E_SUPPORT = ROOT / "e2e-test/src/test/kotlin/me/rgunny/kachi/e2e/support"
EXPORTERS = ("kafka-exporter", "mysql-exporter", "mongodb-exporter", "redis-exporter")


def write_executable(path: Path, text: str) -> None:
    path.write_text(text, encoding="utf-8")
    path.chmod(0o755)


class ExporterDefinitionTests(unittest.TestCase):
    def test_e2e_runs_the_exporters_of_the_compose_file(self):
        e2e = (E2E_SUPPORT / "KachiObservability.kt").read_text(encoding="utf-8")
        for name in EXPORTERS:
            service = COMPOSE.read_text(encoding="utf-8").split(f"\n  {name}:\n", 1)[1].split("depends_on:", 1)[0]
            options = [option for option in re.findall(r'- "(--[^"]+)"', service) if not option.startswith("--kafka.server=")]
            with self.subTest(exporter=name):
                self.assertTrue(options)
                self.assertEqual([], [value for value in [re.search(r"image: (\S+)", service)[1], *options] if f'"{value}"' not in e2e])

    def test_e2e_gives_redis_exporter_the_permissions_of_the_compose_file(self):
        compose = (ROOT / "infra/docker-compose.redis.yml").read_text(encoding="utf-8")
        permissions = re.search(r'--user exporter on "#\$\$hash" (.+)', compose)[1].split()
        e2e = (E2E_SUPPORT / "KachiInfrastructure.kt").read_text(encoding="utf-8")
        self.assertIn(", ".join(f'"{permission}"' for permission in permissions), e2e)


class ExporterPasswordTests(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        (self.root / "scripts").mkdir()
        shutil.copy(ROOT / "scripts/infra.sh", self.root / "scripts/infra.sh")
        shutil.copytree(ROOT / "infra/mysql", self.root / "infra/mysql")
        write_executable(self.root / "docker", f'#!/bin/sh\necho "$@" >>"{self.root}/docker.log"\n')

    def start(self, target: str, dotenv: str) -> tuple[subprocess.CompletedProcess, str]:
        (self.root / ".env.local").write_text(dotenv, encoding="utf-8")
        result = subprocess.run(
            ["bash", str(self.root / "scripts/infra.sh"), target, "start"],
            env={"PATH": f"{self.root}:{os.environ['PATH']}"}, capture_output=True, text=True,
        )
        log = self.root / "docker.log"
        return result, log.read_text(encoding="utf-8") if log.exists() else ""

    def test_missing_passwords_are_named_before_starting(self):
        result, docker = self.start("exporters", "MYSQL_EXPORTER_PASSWORD=\n")
        self.assertEqual(1, result.returncode)
        self.assertIn("MYSQL_EXPORTER_PASSWORD is required", result.stderr)
        self.assertIn("REDIS_EXPORTER_PASSWORD is required", result.stderr)
        self.assertEqual("", docker)

    def test_mysql_starts_without_the_exporter_password(self):
        result, docker = self.start("mysql", "")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("up -d --wait mysql", docker)

    def test_exporter_start_creates_the_mysql_accounts(self):
        result, docker = self.start("mysql-exporter", "MYSQL_EXPORTER_PASSWORD=value\n")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, docker.count("exec -T mysql bash -s"))


class ExporterAccountTests(unittest.TestCase):
    def run_script(self, password: str) -> tuple[subprocess.CompletedProcess, str]:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_executable(root / "mysql", f'#!/bin/sh\ncat >"{root}/sql"\n')
            result = subprocess.run(
                ["bash", str(ROOT / "infra/mysql/exporter-account.sh")], capture_output=True, text=True,
                env={"PATH": f"{root}:{os.environ['PATH']}", "MYSQL_ROOT_PASSWORD": "root", "MYSQL_EXPORTER_PASSWORD": password},
            )
            sql = root / "sql"
            return result, sql.read_text(encoding="utf-8") if sql.exists() else ""

    def test_account_has_the_password_and_no_grant(self):
        result, sql = self.run_script("ex'port\\er")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("ALTER USER 'kachi_exporter'@'%' IDENTIFIED BY 'ex''port\\\\er'", sql)
        self.assertNotIn("GRANT", sql)

    def test_empty_password_leaves_the_account_alone(self):
        result, sql = self.run_script("")
        self.assertEqual(0, result.returncode)
        self.assertIn("MYSQL_EXPORTER_PASSWORD is empty", result.stderr)
        self.assertEqual("", sql)


if __name__ == "__main__":
    unittest.main()
