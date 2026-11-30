import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


SUITE = Path(__file__).with_name("suite.py")
ADB = """#!/usr/bin/env python3
import json
import os
import sys

args = sys.argv[1:]
with open(os.environ["ADB_LOG"], "a") as log:
    log.write(json.dumps(args) + "\\n")
scenario = os.environ["ADB_SCENARIO"]
if args == ["devices", "-l"]:
    print("List of devices attached")
    if scenario != "missing-tv":
        print("tv-serial device model:SHIELD")
    if scenario != "missing":
        state = scenario if scenario in {"offline", "unauthorized"} else "device"
        print(f"phone-serial {state} model:Android")
    raise SystemExit(0)
_, serial, _, *command = args
if serial == "phone-serial" and scenario == "unreachable":
    raise SystemExit(1)
if command == ["getprop", "sys.boot_completed"]:
    print("1")
elif command == ["getprop", "ro.kernel.qemu"]:
    print("1" if serial == "phone-serial" and scenario == "emulator" else "")
elif command == ["pm", "list", "features"]:
    if serial == "tv-serial" or scenario == "wrong-type":
        print("feature:android.software.leanback")
elif command[:3] == ["pm", "list", "packages"]:
    if serial != "phone-serial" or scenario != "no-app":
        print(f"package:{command[3]}")
elif command[:2] == ["dumpsys", "package"]:
    print("    versionName=1.9.0-test")
elif command == ["dumpsys", "media_session"]:
    pass
else:
    raise SystemExit(42)
"""


class PhysicalPreflightTest(unittest.TestCase):
    def run_suite(self, scenario, *options):
        with tempfile.TemporaryDirectory() as temp:
            directory = Path(temp)
            adb = directory / "adb"
            adb.write_text(ADB)
            adb.chmod(0o755)
            log = directory / "commands.jsonl"
            env = {**os.environ, "PATH": f"{directory}{os.pathsep}{os.environ['PATH']}",
                   "ADB_LOG": str(log), "ADB_SCENARIO": scenario}
            result = subprocess.run(
                [sys.executable, str(SUITE), "--tv", "tv-serial", "--phone", "phone-serial",
                 "--rating-key", "42", "--server-id", "fixture-server", *options],
                env=env, capture_output=True, text=True, timeout=10,
            )
            self.assertTrue(log.exists(), result.stderr)
            return result, [json.loads(line) for line in log.read_text().splitlines()]

    def test_unavailable_phone_blocks_all_device_actions(self):
        for scenario, reason in (("missing", "missing"), ("offline", "offline"),
                                 ("unauthorized", "unauthorized"), ("unreachable", "unreachable"),
                                 ("emulator", "physical"), ("wrong-type", "phone"), ("no-app", "installed")):
            with self.subTest(scenario=scenario):
                result, commands = self.run_suite(scenario)
                self.assertNotEqual(0, result.returncode)
                self.assertTrue(all(command == ["devices", "-l"] or command[3] in
                                    {"getprop", "pm", "dumpsys"} for command in commands), commands)
                self.assertIn("phone-serial", result.stderr)
                self.assertIn(reason, result.stderr)

    def test_check_only_reports_both_installed_builds_without_input(self):
        result, commands = self.run_suite("healthy", "--check")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("TV (tv-serial): 1.9.0-test", result.stdout)
        self.assertIn("Phone (phone-serial): 1.9.0-test", result.stdout)
        self.assertTrue(all(command == ["devices", "-l"] or command[3] in
                            {"getprop", "pm", "dumpsys"} for command in commands), commands)

    def test_missing_tv_stops_before_any_phone_command(self):
        result, commands = self.run_suite("missing-tv")
        self.assertNotEqual(0, result.returncode)
        self.assertEqual([["devices", "-l"]], commands)
        self.assertIn("TV (tv-serial) is missing", result.stderr)


if __name__ == "__main__":
    unittest.main()
