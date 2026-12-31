"""Redis의 계정이 비밀번호가 있을 때만 만들어지고, 서로의 key를 읽는 권한을 받지 않는지 확인한다."""

import hashlib
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
KEYS = {
    "exporter": set(),
    "gateway": {"~gateway:*"},
    "user-service": {"~login_code:*", "~refresh_token:*"},
    "notification-service": {"~notification:request:*"},
    "notification-worker": {
        "~notification:dispatch:*", "~notification:sent:*", "~notification:vendor-idempotency:*", "~notification:recipient:*",
    },
}
PASSWORDS = {
    "exporter": "REDIS_EXPORTER_PASSWORD",
    "gateway": "GATEWAY_REDIS_PASSWORD",
    "user-service": "USER_SERVICE_REDIS_PASSWORD",
    "notification-service": "NOTIFICATION_SERVICE_REDIS_PASSWORD",
    "notification-worker": "NOTIFICATION_WORKER_REDIS_PASSWORD",
}


class RedisAccountTest(unittest.TestCase):
    def run_script(self, passwords: dict[str, str]) -> subprocess.CompletedProcess:
        with tempfile.TemporaryDirectory() as directory:
            entrypoint = Path(directory) / "docker-entrypoint.sh"
            entrypoint.write_text("#!/bin/sh\nprintf '%s\\n' \"$@\"\n", encoding="utf-8")
            entrypoint.chmod(0o755)
            # key 패턴이 현재 폴더의 파일 이름으로 펼쳐지는지 드러내는 파일
            (Path(directory) / "~gateway:file").touch()
            return subprocess.run(
                ["sh", str(REPO / "infra/redis/start-with-accounts.sh"), "redis-server", "--appendonly", "yes"],
                env={"PATH": f"{directory}:{os.environ['PATH']}", **passwords}, cwd=directory, capture_output=True, text=True,
            )

    def start(self, passwords: dict[str, str]) -> tuple[dict[str, list[str]], list[str], str]:
        """띄운 계정마다의 권한, 계정 앞의 기동 인자, 표준 오류."""
        result = self.run_script(passwords)
        self.assertEqual(0, result.returncode, result.stderr)
        head, *users = result.stdout.split("--user\n")
        accounts = {name: rules for name, *rules in (user.splitlines() for user in users)}
        return accounts, head.splitlines(), result.stderr

    def test_every_account_reads_only_its_own_keys(self):
        accounts, head, _ = self.start({"REDIS_PASSWORD": "root", **{key: name for name, key in PASSWORDS.items()}})

        self.assertEqual(["redis-server", "--appendonly", "yes", "--requirepass", "root"], head)
        self.assertEqual(KEYS, {name: {rule for rule in rules if rule.startswith(("~", "%", "allkeys"))} for name, rules in accounts.items()})
        for name, rules in accounts.items():
            with self.subTest(account=name):
                self.assertEqual(["on", "#" + hashlib.sha256(name.encode()).hexdigest(), "resetkeys", "resetchannels", "-@all"], rules[:5])

    def test_does_not_start_without_the_default_password(self):
        result = self.run_script({"REDIS_PASSWORD": "", "GATEWAY_REDIS_PASSWORD": "value"})

        self.assertEqual(1, result.returncode)
        self.assertEqual("", result.stdout)
        self.assertIn("REDIS_PASSWORD is required", result.stderr)

    def test_accounts_without_a_password_are_skipped_and_named(self):
        accounts, _, stderr = self.start({"REDIS_PASSWORD": "root", "USER_SERVICE_REDIS_PASSWORD": "value"})

        self.assertEqual(["user-service"], list(accounts))
        for name in set(PASSWORDS) - {"user-service"}:
            self.assertIn(f"{PASSWORDS[name]} is empty. skipped the account {name}.", stderr)


if __name__ == "__main__":
    unittest.main()
