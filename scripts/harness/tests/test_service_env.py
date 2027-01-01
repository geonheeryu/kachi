"""app.sh가 띄우는 서비스에 그 서비스의 비밀 값만 넘어가는지와, 모든 키의 받는 쪽이 목록에 있는지 확인한다."""

import os
import re
import shutil
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
NOT_SERVICES = {"none", "public"}
# 셸이나 컨테이너가 정하는 키
SHELL_KEYS = {"HOSTNAME"}


def read_receivers() -> dict[str, list[str]]:
    receivers = {}
    for line in (REPO / "scripts/env-keys.txt").read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            key, *names = line.split()
            if key in receivers:
                raise AssertionError(f"{key}가 두 번 적힘")
            receivers[key] = names
    return receivers


def shell_only_keys(receivers: dict[str, list[str]]) -> set[str]:
    return {key for key, names in receivers.items() if names[0] == "shell"}


def service_names() -> list[str]:
    text = (REPO / "scripts/app.sh").read_text(encoding="utf-8")
    return re.search(r"(?m)^SERVICES=\((.*)\)$", text).group(1).split()


class KeyListTest(unittest.TestCase):
    def test_lists_every_key_of_the_example(self):
        example = re.findall(r"(?m)^([A-Z][A-Z0-9_]*)=", (REPO / ".env.example").read_text(encoding="utf-8"))

        receivers = read_receivers()
        self.assertEqual(sorted(example), sorted(set(receivers) - shell_only_keys(receivers)))

    def test_receivers_are_services_or_one_marker(self):
        services = set(service_names())
        for key, names in read_receivers().items():
            with self.subTest(key=key):
                names = names[1:] if names[0] == "shell" else names
                self.assertTrue(names)
                self.assertTrue(set(names) <= services or (len(names) == 1 and names[0] in NOT_SERVICES), names)

    def test_service_receives_every_key_its_settings_read(self):
        receivers = read_receivers()
        for service in service_names():
            for path in (REPO / service / "src/main/resources").glob("application*.yaml"):
                for key in set(re.findall(r"\$\{([A-Z][A-Z0-9_]*)", path.read_text(encoding="utf-8"))):
                    if key not in SHELL_KEYS:
                        with self.subTest(file=path.relative_to(REPO), key=key):
                            self.assertIn(key, receivers)
                            self.assertTrue(service in receivers[key] or receivers[key] == ["public"], receivers[key])


class ServiceEnvironmentTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        (self.root / "scripts").mkdir()
        for name in ("app.sh", "env-keys.txt"):
            shutil.copy(REPO / "scripts" / name, self.root / "scripts")
        gradlew = self.root / "gradlew"
        gradlew.write_text('#!/bin/sh\nenv >"$2.tmp"\nmv "$2.tmp" "$2.env"\n', encoding="utf-8")
        gradlew.chmod(0o755)
        self.receivers = read_receivers()

    def start(self, service: str, exported: dict[str, str]) -> subprocess.CompletedProcess:
        return subprocess.run(
            ["bash", str(self.root / "scripts/app.sh"), service, "start"],
            env={"PATH": os.environ["PATH"], **exported}, capture_output=True, text=True,
        )

    def received(self, service: str, exported: dict[str, str]) -> set[str]:
        output = self.root / f":{service}:bootRun.env"
        output.unlink(missing_ok=True)
        result = self.start(service, exported)
        self.assertEqual(0, result.returncode, result.stderr)
        deadline = time.monotonic() + 10
        while not output.exists() and time.monotonic() < deadline:
            time.sleep(0.02)
        (self.root / ".run" / f"{service}.pid").unlink()
        self.stderr = result.stderr
        return {line.split("=", 1)[0] for line in output.read_text(encoding="utf-8").splitlines()}

    def expected(self, service: str) -> set[str]:
        return {key for key, names in self.receivers.items() if service in names or names == ["public"]}

    def test_drops_the_secrets_of_other_services_read_from_the_file(self):
        (self.root / ".env.local").write_text("".join(f"{key}=value\n" for key in self.receivers), encoding="utf-8")
        for service in service_names():
            with self.subTest(service=service):
                self.assertEqual(self.expected(service) - shell_only_keys(self.receivers), self.received(service, {}) & set(self.receivers))

    def test_drops_the_secrets_of_other_services_already_exported(self):
        exported = {key: "value" for key in self.receivers}
        for service in service_names():
            with self.subTest(service=service):
                self.assertEqual(self.expected(service), self.received(service, exported) & set(self.receivers))

    def test_drops_the_file_keys_not_allowed_in_the_file_and_prints_their_names(self):
        (self.root / ".env.local").write_text("UNLISTED_SECRET=hidden\nSPRING_MONGODB_URI=hidden\nSPRING_PROFILES_ACTIVE=local\nREDIS_PORT=6379\n", encoding="utf-8")

        received = self.received("ai-service", {"UNLISTED_SECRET": "hidden", "SPRING_MONGODB_URI": "hidden"})

        self.assertFalse({"UNLISTED_SECRET", "SPRING_MONGODB_URI"} & received)
        self.assertLessEqual({"SPRING_PROFILES_ACTIVE", "REDIS_PORT"}, received)
        self.assertEqual("Not passed to ai-service, remove from the env file or list in scripts/env-keys.txt: SPRING_MONGODB_URI UNLISTED_SECRET\n", self.stderr)

    def test_passes_the_telegram_switch_of_the_file_to_the_worker(self):
        (self.root / ".env.local").write_text("KACHI_NOTIFICATION_SENDER_TELEGRAM_ENABLED=false\n", encoding="utf-8")

        received = self.received("notification-worker", {"NOTIFICATION_WORKER_REDIS_PASSWORD": "value"})

        self.assertIn("KACHI_NOTIFICATION_SENDER_TELEGRAM_ENABLED", received)

    def test_does_not_start_without_the_key_list(self):
        (self.root / "scripts/env-keys.txt").unlink()

        result = self.start("user-service", {})

        self.assertEqual(1, result.returncode)
        self.assertFalse((self.root / ".run").exists())


class CycleEnvironmentTest(unittest.TestCase):
    def test_does_not_pass_the_values_of_the_file_to_gradle(self):
        root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, root)
        (root / "scripts").mkdir()
        shutil.copy(REPO / "scripts/cycle.sh", root / "scripts")
        (root / ".env.local").write_text("KACHI_JWT_PRIVATE_KEY=hidden\nKACHI_USER_SERVICE_BASE_URL=http://user\n", encoding="utf-8")
        text = (root / "scripts/cycle.sh").read_text(encoding="utf-8")
        head = text[:text.index("\nMONGO_CONTAINER=")]
        probe = head + '\necho "$KACHI_USER_SERVICE_BASE_URL"\nenv\n'
        (root / "scripts/cycle.sh").write_text(probe, encoding="utf-8")

        result = subprocess.run(["bash", str(root / "scripts/cycle.sh")], env={"PATH": os.environ["PATH"]}, capture_output=True, text=True)

        self.assertTrue(result.stdout.startswith("http://user\n"), result.stderr)
        self.assertNotIn("KACHI_JWT_PRIVATE_KEY", result.stdout)


if __name__ == "__main__":
    unittest.main()
