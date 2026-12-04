from argparse import Namespace
from pathlib import Path
import unittest
from unittest.mock import patch

import configure
import manage


class AutomationTest(unittest.TestCase):
    def setUp(self):
        self.settings = Namespace(
            sony="sony", shield="shield", address="shield.local", check=False,
            sony_apk=Path("sony.apk"), shield_apk=Path("shield.apk"),
        )
        self.dex = Path("service.dex")
        self.stub(manage, "verify_devices")
        self.stub(configure, "verify_apk")
        self.install = self.stub(configure, "install_apk", return_value=False)
        self.stub(configure, "installed_apk", return_value="/base.apk")
        self.startup = self.stub(configure, "startup", return_value="started")
        self.shell = self.stub(manage, "shell", side_effect=self.device_shell)
        self.enable_shortcuts = self.stub(configure, "enable_shortcuts", return_value=False)
        self.stub(configure, "digest", return_value="hash")
        self.stub(configure, "device_digest", return_value="hash")
        self.stub(manage, "running", return_value="123")
        self.install_payload = self.stub(manage, "enable_boot")
        self.stub(configure, "obsolete_apps", return_value=[])

    def stub(self, module, name, **kwargs):
        patcher = patch.object(module, name, **kwargs)
        self.addCleanup(patcher.stop)
        return patcher.start()

    def device_shell(self, serial, command):
        if command.endswith("echo native"):
            return "native"
        if command.endswith("echo ready"):
            return "ready"
        if command == f"cat {manage.DESTINATION}":
            return self.settings.address
        raise AssertionError(f"Unexpected Android shell call for {serial}: {command}")

    def test_configured_run_leaves_pairing_and_capture_running(self):
        self.assertFalse(configure.configure(self.settings, self.dex, None))
        self.install_payload.assert_not_called()
        self.assertTrue(all(call.args == ("sony",) for call in self.startup.call_args_list))

    def test_check_reports_app_changes_without_provisioning(self):
        self.settings.check = True
        self.install.return_value = True
        self.assertTrue(configure.configure(self.settings, self.dex, None))
        self.assertTrue(all(call.args[-1] is True for call in self.install.call_args_list))
        self.install_payload.assert_not_called()
        self.startup.assert_not_called()

    def test_fresh_pairing_stops_before_enabling_capture(self):
        self.startup.return_value = "needs-pairing"
        self.assertIsNone(configure.configure(self.settings, self.dex, None))
        self.enable_shortcuts.assert_not_called()
        self.install_payload.assert_not_called()

    def test_startup_failure_leaves_tvquickactions_installed(self):
        self.enable_shortcuts.return_value = True
        configure.obsolete_apps.return_value = [configure.TVQUICKACTIONS]
        self.stub(configure, "verify_startup", side_effect=RuntimeError("startup failed"))
        with self.assertRaisesRegex(RuntimeError, "startup failed"):
            configure.configure(self.settings, self.dex, None)
        self.assertFalse(any("uninstall" in call.args[1] for call in self.shell.call_args_list))


if __name__ == "__main__":
    unittest.main()
