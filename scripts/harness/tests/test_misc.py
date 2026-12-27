from __future__ import annotations

import unittest

from helpers import BASE_CONFIG, Repo

import install_hooks


class VerifyTests(unittest.TestCase):
    def test_group_stops_at_first_failure(self):
        with Repo({**BASE_CONFIG, "verify": {"fast": ["true", "false", "true"]}}) as repo:
            result = repo.run_script("verify.py", "fast")
            self.assertEqual(result.returncode, 1)
            self.assertEqual(repo.run_script("verify.py", "nope").returncode, 2)


class InstallHooksTests(unittest.TestCase):
    def test_install_and_refuse_foreign_hook(self):
        with Repo() as repo:
            result = repo.run_script("install_hooks.py")
            self.assertEqual(result.returncode, 0, result.stderr)
            hook = install_hooks.hooks_dir(repo.root) / "pre-commit"
            self.assertTrue(hook.exists())
            self.assertTrue(hook.stat().st_mode & 0o111)
            hook.write_text("#!/bin/sh\necho foreign\n")
            self.assertEqual(repo.run_script("install_hooks.py").returncode, 2)
            hook.write_text(f"#!/bin/sh\n{install_hooks.MARKER}\n")
            self.assertEqual(repo.run_script("install_hooks.py", "--uninstall").returncode, 0)
            self.assertFalse(hook.exists())


if __name__ == "__main__":
    unittest.main()
