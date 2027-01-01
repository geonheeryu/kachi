"""admin-token.sh가 토큰만 출력하고 비밀 값을 명령 인자나 출력에 남기지 않는지 확인한다."""

import json
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
LOGIN_ID = "kachi-ops"
PASSWORD = 'pa"ss\\word$HOME`x`='
SERVICE_TOKEN = "test-gateway-token"
TOKENS = {
    "accessToken": "access-token", "accessTokenExpiresAt": "2026-05-20T00:15:00Z",
    "refreshToken": "refresh-token", "refreshTokenExpiresAt": "2026-05-20T12:00:00Z",
}
SUCCESS = {"success": True, "data": TOKENS, "error": None}
FAILURE = {"success": False, "data": None, "error": {"code": "ADMIN_LOGIN_FAILED", "message": "아이디나 비밀번호가 올바르지 않습니다"}}

CURL = """#!/bin/sh
printf "%s\\n" "$@" >"{root}/args"
for arg; do
  case "$arg" in @/dev/fd/*) cat "${{arg#@}}" >"{root}/header" ;; esac
done
cat >"{root}/body"
cat "{root}/response"
"""


class AdminTokenTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        (self.root / "scripts").mkdir()
        (self.root / "bin").mkdir()
        shutil.copy(REPO / "scripts/admin-token.sh", self.root / "scripts")
        curl = self.root / "bin/curl"
        curl.write_text(CURL.format(root=self.root), encoding="utf-8")
        curl.chmod(0o755)

    def run_script(self, response: str, exported: dict[str, str] | None = None) -> subprocess.CompletedProcess:
        (self.root / "response").write_text(response, encoding="utf-8")
        env = {"PATH": f"{self.root / 'bin'}:{os.environ['PATH']}", **(exported or {})}
        return subprocess.run(["bash", str(self.root / "scripts/admin-token.sh")], env=env, capture_output=True, text=True)

    def write_env(self, name: str, text: str):
        (self.root / name).write_text(text, encoding="utf-8")

    def body(self) -> dict:
        return json.loads((self.root / "body").read_text(encoding="utf-8"))

    def test_prints_only_the_token(self):
        self.write_env(".env.local", f"KACHI_ADMIN_LOGIN_ID={LOGIN_ID}\nKACHI_SERVICE_TOKEN_GATEWAY={SERVICE_TOKEN}\nKACHI_ADMIN_PASSWORD={PASSWORD}\n")

        result = self.run_script(json.dumps(SUCCESS))

        self.assertEqual((0, "access-token\n", ""), (result.returncode, result.stdout, result.stderr))
        self.assertEqual({"loginId": LOGIN_ID, "password": PASSWORD}, self.body())
        args = (self.root / "args").read_text(encoding="utf-8")
        self.assertIn("http://127.0.0.1:8080/api/v1/internal/auth/admin/login", args)
        self.assertNotIn(PASSWORD, args)
        self.assertNotIn(LOGIN_ID, args)
        self.assertNotIn(SERVICE_TOKEN, args)
        self.assertEqual(f"X-Internal-Token: {SERVICE_TOKEN}\n", (self.root / "header").read_text(encoding="utf-8"))

    def test_exported_value_comes_before_the_files_and_empty_lines_are_skipped(self):
        self.write_env(".env.local", f"KACHI_ADMIN_LOGIN_ID=file-ops\nKACHI_SERVICE_TOKEN_GATEWAY={SERVICE_TOKEN}\nKACHI_ADMIN_PASSWORD=\n")
        self.write_env(".env", "KACHI_ADMIN_PASSWORD=from-env-file\n")

        self.run_script(json.dumps(SUCCESS), {"KACHI_ADMIN_LOGIN_ID": "shell-ops"})

        self.assertEqual({"loginId": "shell-ops", "password": "from-env-file"}, self.body())

    def test_last_line_without_a_newline_is_read_alone(self):
        self.write_env(".env.local", f"KACHI_ADMIN_LOGIN_ID={LOGIN_ID}\nKACHI_SERVICE_TOKEN_GATEWAY={SERVICE_TOKEN}\nKACHI_ADMIN_PASSWORD=from-local-file")
        self.write_env(".env", "# shared settings\n")

        self.run_script(json.dumps(SUCCESS))

        self.assertEqual("from-local-file", self.body()["password"])

    def test_missing_value_ends_before_the_request(self):
        values = {"KACHI_ADMIN_LOGIN_ID": LOGIN_ID, "KACHI_ADMIN_PASSWORD": PASSWORD, "KACHI_SERVICE_TOKEN_GATEWAY": SERVICE_TOKEN}
        for missing in values:
            with self.subTest(missing=missing):
                self.write_env(".env.local", "".join(f"{key}={'' if key == missing else value}\n" for key, value in values.items()))

                result = self.run_script(json.dumps(SUCCESS))

                self.assertEqual((1, ""), (result.returncode, result.stdout))
                self.assertIn(missing, result.stderr)
                self.assertFalse((self.root / "args").exists())

    def test_failed_login_prints_the_error_code_without_the_password(self):
        self.write_env(".env.local", f"KACHI_ADMIN_LOGIN_ID={LOGIN_ID}\nKACHI_SERVICE_TOKEN_GATEWAY={SERVICE_TOKEN}\nKACHI_ADMIN_PASSWORD={PASSWORD}\n")
        for response, reason in ((json.dumps(FAILURE), "ADMIN_LOGIN_FAILED"), ("<html>", "unexpected response"), ("", "unexpected response")):
            with self.subTest(response=response):
                result = self.run_script(response)

                self.assertEqual((1, "", f"Login failed: {reason}\n"), (result.returncode, result.stdout, result.stderr))


if __name__ == "__main__":
    unittest.main()
