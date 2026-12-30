"""로컬 인프라와 서비스의 비밀번호에 기본값이 없고, 값이 없으면 기동이 실패하는지 확인한다."""

import os
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]


def write_executable(path: Path, text: str) -> None:
    path.write_text(text, encoding="utf-8")
    path.chmod(0o755)


class ComposeSecretTest(unittest.TestCase):
    SECRETS = {
        "infra/docker-compose.mysql.yml": ("MYSQL_ROOT_PASSWORD", "MYSQL_PASSWORD"),
        "infra/docker-compose.redis.yml": ("REDIS_PASSWORD",),
    }

    ACCOUNT_SECRETS = {
        "infra/docker-compose.mysql.yml": ("MYSQL_EXPORTER_PASSWORD",),
        "infra/docker-compose.redis.yml": (
            "REDIS_EXPORTER_PASSWORD", "GATEWAY_REDIS_PASSWORD", "USER_SERVICE_REDIS_PASSWORD",
            "NOTIFICATION_SERVICE_REDIS_PASSWORD", "NOTIFICATION_WORKER_REDIS_PASSWORD",
        ),
        "infra/docker-compose.observability.yml": ("MYSQL_EXPORTER_PASSWORD", "REDIS_EXPORTER_PASSWORD"),
    }

    def test_secret_has_no_default(self):
        for name, keys in [*self.SECRETS.items(), *self.ACCOUNT_SECRETS.items()]:
            text = (REPO / name).read_text(encoding="utf-8")
            for key in keys:
                with self.subTest(file=name, key=key):
                    self.assertEqual({""}, set(re.findall(r"\$\{" + key + r":?-?([^}]*)\}", text)))

    def test_entrypoint_names_the_missing_secret(self):
        name = "infra/docker-compose.mysql.yml"
        text = (REPO / name).read_text(encoding="utf-8")
        script = re.search(r"(?ms)^      - \|\n(.*?)^      - docker-entrypoint", text).group(1).replace("$$", "$")
        for key in self.SECRETS[name]:
            with self.subTest(key=key):
                env = {"PATH": os.environ["PATH"], **{k: "value" for k in self.SECRETS[name] if k != key}}
                result = subprocess.run(["sh", "-c", script], env=env, capture_output=True, text=True)
                self.assertEqual(1, result.returncode)
                self.assertIn(f"{key} is required", result.stderr)


class AppStartTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        (self.root / "scripts").mkdir()
        for name in ("app.sh", "env-keys.txt"):
            shutil.copy(REPO / "scripts" / name, self.root / "scripts")
        write_executable(self.root / "gradlew", "#!/bin/sh\n")
        resources = Path("user-service/src/main/resources")
        (self.root / resources).mkdir(parents=True)
        shutil.copy(REPO / resources / "application-local.yaml", self.root / resources)

    def start(self, dotenv: str) -> subprocess.CompletedProcess:
        (self.root / ".env.local").write_text(dotenv, encoding="utf-8")
        return subprocess.run(
            ["bash", str(self.root / "scripts/app.sh"), "user-service", "start"],
            env={"PATH": os.environ["PATH"]}, capture_output=True, text=True,
        )

    def test_missing_and_empty_keys_are_named(self):
        result = self.start("MYSQL_PASSWORD=value\nUSER_SERVICE_REDIS_PASSWORD=\n")

        self.assertEqual(1, result.returncode)
        self.assertIn("KACHI_JWT_PRIVATE_KEY KACHI_OAUTH2_COOKIE_SECRET KACHI_USER_BINDING_KEY KAKAO_ADMIN_KEY USER_SERVICE_REDIS_PASSWORD", result.stderr)
        self.assertNotIn("MYSQL_PASSWORD", result.stderr)
        self.assertFalse((self.root / ".run").exists())

    def test_starts_when_every_key_has_a_value(self):
        result = self.start("MYSQL_PASSWORD=value\nUSER_SERVICE_REDIS_PASSWORD=value\nKACHI_USER_BINDING_KEY=value\nKACHI_OAUTH2_COOKIE_SECRET=value\nKAKAO_ADMIN_KEY=value\nKACHI_JWT_PRIVATE_KEY=value\n")

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue((self.root / ".run/user-service.pid").exists())


class ChangePasswordsTest(unittest.TestCase):
    def test_alters_both_accounts_with_the_current_root_password(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            write_executable(root / "mysql", f'#!/bin/sh\nprintf %s "$MYSQL_PWD" >"{root}/login"\ncat >"{root}/sql"\n')
            result = subprocess.run(
                ["bash", "-c", (REPO / "infra/mysql/change-passwords.sh").read_text(encoding="utf-8")],
                input="old root\n", capture_output=True, text=True,
                env={
                    "PATH": f"{root}:{os.environ['PATH']}",
                    "MYSQL_ROOT_PASSWORD": "new'root\\", "MYSQL_USER": "rgunny", "MYSQL_PASSWORD": "new-user",
                },
            )

            self.assertEqual(0, result.returncode, result.stderr)
            self.assertEqual("old root", (root / "login").read_text(encoding="utf-8"))
            sql = (root / "sql").read_text(encoding="utf-8")
            self.assertIn("'root'@'localhost' IDENTIFIED BY 'new''root\\\\'", sql)
            self.assertIn("'root'@'%' IDENTIFIED BY 'new''root\\\\'", sql)
            self.assertIn("'rgunny'@'%' IDENTIFIED BY 'new-user'", sql)
            self.assertNotIn("new-user", result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
