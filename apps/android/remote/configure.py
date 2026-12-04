#!/usr/bin/env python3
"""Converge the Watchtower remote setup from an authorized provisioning controller."""

import argparse
import hashlib
from pathlib import Path
import re
import shlex
import subprocess
import sys
import tempfile
import time

import manage


STARTUP = "io.github.jovalle.watchtower.remote.bootstrap"
SHORTCUT = f"{manage.APP}/{manage.APP}.remote.RemoteShortcutService"
PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"
SIGNER = "23fbc60de55dd8acfe8423a2c163282ef80f7fcd51ebd02a11c52fac75082c4d"
TVQUICKACTIONS = "dev.vodik7.tvquickactions"
NEEDS_PAIRING = 3


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def device_digest(serial, path):
    quoted = shlex.quote(path)
    result = manage.shell(serial, f"if test -r {quoted}; then sha256sum {quoted}; fi")
    return result.split()[0] if result else None


def installed_apk(serial, package):
    lines = manage.shell(serial, f"pm path --user 0 {package} || true").splitlines()
    return next((line.removeprefix("package:") for line in lines
                 if line.startswith("package:") and line.endswith("/base.apk")), None)


def verify_apk(path, package):
    tools = manage.build_tools()
    actual = manage.run(str(tools / "aapt2"), "dump", "packagename", str(path), capture=True)
    signature = manage.run(str(tools / "apksigner"), "verify", "--print-certs", str(path), capture=True)
    if actual != package or f"Signer #1 certificate SHA-256 digest: {SIGNER}" not in signature.splitlines():
        raise RuntimeError(f"{path} must be the production-signed APK for {package}")


def install_apk(serial, package, path, check):
    current = installed_apk(serial, package)
    expected = digest(path)
    if current and device_digest(serial, current) == expected:
        return False
    if not check:
        manage.run("adb", "-s", serial, "install", "--user", "0", "-r", str(path), timeout=180)
        current = installed_apk(serial, package)
        if not current or device_digest(serial, current) != expected:
            raise RuntimeError(f"Could not verify the installed APK for {package}")
    return True


def startup(serial, action="STATUS", pairing=None):
    command = f"am broadcast --user 0 --receiver-foreground -n {STARTUP}/.PairReceiver -a {STARTUP}.{action}"
    if pairing:
        # Read the ephemeral code over stdin so it does not reach the controller's process arguments.
        manage.shell(serial, 'read -r port code && ' + command + ' --ei port "$port" --es code "$code"', pairing)
        return startup(serial)
    reply = manage.shell(serial, command)
    result = re.search(r'Broadcast completed: result=-1, data="([a-z-]+)"', reply)
    if not result:
        raise RuntimeError("The Sony did not return startup status. Verify the signed startup APK is installed.")
    return result.group(1)


def enable_shortcuts(shield, check):
    read = "settings --user 0 get secure "
    services = manage.shell(shield, read + "enabled_accessibility_services")
    enabled = manage.shell(shield, read + "accessibility_enabled") == "1"
    existing = [service for service in services.split(":") if service and service != "null"]
    already_listed = SHORTCUT in existing or f"{manage.APP}/.remote.RemoteShortcutService" in existing
    if not check:
        write = "settings --user 0 put secure "
        if not already_listed:
            updated = ":".join([*existing, SHORTCUT])
            manage.shell(shield, write + f"enabled_accessibility_services {shlex.quote(updated)}")
        if not enabled:
            manage.shell(shield, write + "accessibility_enabled 1")
    return not (enabled and already_listed)


def obsolete_apps(serial):
    output = manage.shell(serial, "pm list packages --user 0 " + TVQUICKACTIONS)
    return re.findall(rf"^package:({re.escape(TVQUICKACTIONS)}(?:\.[A-Za-z0-9_]+)*)$", output, re.MULTILINE)


def capture_ready(sony):
    return (bool(manage.running(sony, "capture"))
            and manage.shell(sony, f"test ! -f {manage.DEVICE_DIR}/ready || echo ready") == "ready")


def verify_startup(sony):
    for _ in range(30):
        status = startup(sony)
        if status == "start-failed":
            break
        if status == "started" and capture_ready(sony):
            return
        time.sleep(2)
    raise RuntimeError("The Sony startup companion did not confirm local startup and input capture. "
                       "Wake the Sony and its Bluetooth remote, and check the companion's Wireless Debugging pairing.")


def configure(args, dex, pairing):
    sony, shield, address = args.sony, args.shield, args.address
    manage.verify_devices(sony, shield)
    if not installed_apk(shield, "com.plexapp.android"):
        raise RuntimeError("Install Plex from Google Play on the SHIELD before configuring its shortcut")
    verify_apk(args.shield_apk, manage.APP)
    verify_apk(args.sony_apk, STARTUP)
    first_install = not installed_apk(sony, STARTUP)
    sony_updated = install_apk(sony, STARTUP, args.sony_apk, args.check)
    shield_updated = install_apk(shield, manage.APP, args.shield_apk, args.check)
    if args.check and sony_updated:
        return True
    if first_install:
        # Launch once to clear Android's initial stopped state so the boot receiver can run.
        manage.shell(sony, f"am start -W --user 0 -n {STARTUP}/.SetupActivity")
    status = startup(sony)
    permission_changed = status == "needs-permission"
    if permission_changed:
        if args.check:
            return True
        manage.shell(sony, f"pm grant --user 0 {STARTUP} {PERMISSION}")
        status = startup(sony)
    if status == "needs-pairing":
        if args.check:
            return True
        if pairing is None:
            return None
        status = startup(sony, "PAIR", pairing)
        if status == "needs-pairing":
            raise RuntimeError("Sony local pairing failed. Open a fresh Wireless Debugging pairing dialog and retry.")

    shortcuts_changed = enable_shortcuts(shield, args.check)
    boot = manage.DEVICE_DIR + "/boot"
    native = manage.DEVICE_DIR + "/native-listener"
    payload_current = (
        device_digest(sony, manage.DEX) == digest(dex)
        and device_digest(sony, boot) == digest(manage.ROOT / "boot")
        and manage.shell(sony, f"test ! -f {native} || echo native") == "native"
        and manage.shell(sony, f"cat {manage.DESTINATION}") == address
    )
    # The live capture owns the listener's connection, so a second probe would time out.
    link_ok = payload_current and capture_ready(sony)
    needs_start = (not (link_ok and status == "started")
                   or sony_updated or shield_updated or shortcuts_changed or permission_changed or pairing is not None)
    obsolete = [(serial, package) for serial in (sony, shield) for package in obsolete_apps(serial)]
    if args.check:
        return needs_start or bool(obsolete)

    if not link_ok:
        manage.enable_boot(sony, shield, address, dex, start_worker=False)
    if needs_start:
        startup(sony, "START")
    verify_startup(sony)
    for serial, package in obsolete:
        result = manage.shell(serial, f"pm uninstall -k --user 0 {package}")
        if result != "Success":
            raise RuntimeError(f"Android could not remove {package}")
    return needs_start or bool(obsolete)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sony")
    parser.add_argument("shield")
    parser.add_argument("address")
    parser.add_argument("sony_apk", type=Path)
    parser.add_argument("shield_apk", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true")
    mode.add_argument("--pair", action="store_true", help="Read the Sony pairing port and code from stdin")
    args = parser.parse_args()
    pairing = None
    if args.pair:
        answer = sys.stdin.readline().split()
        if (len(answer) != 2 or not re.fullmatch(r"[0-9]{1,5}", answer[0])
                or not 1 <= int(answer[0]) <= 65535 or not re.fullmatch(r"[0-9]{6}", answer[1])):
            parser.error("Enter the Sony pairing port and six-digit code")
        pairing = " ".join(answer) + "\n"

    with tempfile.TemporaryDirectory(prefix="watchtower-remote-") as temporary:
        changed = configure(args, manage.compile_remote(Path(temporary)), pairing)
    if changed is None:
        return NEEDS_PAIRING
    print("WATCHTOWER_REMOTE_CHANGED" if changed else "WATCHTOWER_REMOTE_CURRENT")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, RuntimeError, ValueError, subprocess.SubprocessError) as failure:
        sys.exit(str(failure))
