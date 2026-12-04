#!/usr/bin/env python3
"""Build, pair, and manage the Watchtower Android TV remote helpers over ADB."""

import argparse
import base64
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import time


ROOT = Path(__file__).resolve().parent
DEVICE_DIR = "/data/local/tmp/watchtower-remote"
DEX = f"{DEVICE_DIR}/service.dex"
PEER = f"{DEVICE_DIR}/peer"
DESTINATION = f"{DEVICE_DIR}/destination"
MAIN = "io.github.jovalle.watchtower.remote.Main"
COMMAND = f"CLASSPATH={DEX} /system/bin/app_process /system/bin {MAIN}"
APP = "io.github.jovalle.watchtower.tv"
PAIRING = f"{APP}/{APP}.remote.RemotePairingReceiver"


def run(*args, capture=False, stdin=None, timeout=45):
    result = subprocess.run(args, input=stdin, text=True, capture_output=capture, timeout=timeout)
    if result.returncode:
        detail = (result.stderr or result.stdout or "").strip()
        raise RuntimeError(f"{args[0]} exited with status {result.returncode}" + (f"\n{detail}" if detail else ""))
    return result.stdout.strip() if capture else None


def shell(serial, command, stdin=None):
    return run("adb", "-s", serial, "shell", "-T", command, capture=True, stdin=stdin)


def build_tools():
    sdk = Path(os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT") or Path.home() / "Library/Android/sdk")
    return sdk / "build-tools/36.0.0"


def compile_remote(directory, test=False):
    tools = build_tools()
    sdk = tools.parent.parent
    platform = sdk / "platforms/android-36/android.jar"
    d8 = tools / "d8"
    java_home = os.getenv("JAVA_HOME")
    java = Path(java_home) / "bin" if java_home else None
    javac = str(java / "javac") if java else shutil.which("javac")
    java_command = str(java / "java") if java else shutil.which("java")
    if not platform.is_file() or not d8.is_file() or not javac:
        raise RuntimeError("Set JAVA_HOME to JDK 21 and ANDROID_HOME to an SDK with API 36 and build-tools 36.0.0")
    classes = directory / "classes"
    classes.mkdir()
    sources = sorted(path for folder in ("src", "common") for path in (ROOT / folder).rglob("*.java"))
    run(javac, "--release", "11", "-classpath", str(platform), "-d", str(classes), *map(str, sources))
    if test:
        tests = directory / "tests"
        tests.mkdir()
        classpath = os.pathsep.join(map(str, (classes, platform)))
        run(javac, "--release", "11", "-classpath", classpath,
            "-d", str(tests), *map(str, sorted((ROOT / "test").glob("*.java"))))
        run(java_command, "-classpath", os.pathsep.join(map(str, (tests, classes, platform))),
            "io.github.jovalle.watchtower.remote.CaptureTest")
        return
    run(str(d8), "--min-api", "28", "--lib", str(platform), "--output", str(directory),
        *map(str, sorted(classes.rglob("*.class"))))
    return directory / "classes.dex"


def verify_devices(sony, shield):
    if sony == shield:
        raise RuntimeError("Pass distinct ADB serials for the Sony and SHIELD")
    for serial, maker in ((sony, "sony"), (shield, "nvidia")):
        actual = shell(serial, "getprop ro.product.manufacturer")
        if actual.lower() != maker:
            raise RuntimeError(f"{serial} reports manufacturer {actual!r}, expected {maker}")


def process_command(role):
    # Confirm the saved PID still belongs to this worker before querying or signaling it.
    expected = f" /system/bin {MAIN} {role} {PEER}"
    return (
        f"pid=$(cat {DEVICE_DIR}/pid 2>/dev/null) || exit 1; "
        "case \"$pid\" in ''|*[!0-9]*) exit 1;; esac; "
        "actual=$(tr '\\000' ' ' < /proc/\"$pid\"/cmdline 2>/dev/null) || exit 1; "
        f"case \"$actual\" in *{shlex.quote(expected)}*) ;; *) exit 1;; esac; "
    )


def running(serial, role):
    try:
        return shell(serial, process_command(role) + "printf '%s\\n' \"$pid\"")
    except RuntimeError:
        return None


def stop(serial, role):
    if not running(serial, role):
        return
    shell(serial, f"touch {DEVICE_DIR}/stop")
    for _ in range(40):
        if not running(serial, role):
            return
        time.sleep(0.15)
    raise RuntimeError(f"The {role} worker did not stop")


def start(serial, role, host=None):
    if running(serial, role):
        return
    arguments = shlex.join([role, PEER] + ([host] if host else []))
    command = f"/system/bin/nohup /system/bin/env {COMMAND} {arguments}"
    shell(serial, f"umask 077; test -f {DEX} && test -f {PEER} && "
          f"rm -f {DEVICE_DIR}/stop && "
          f"{{ {command} </dev/null >{DEVICE_DIR}/log 2>&1 & echo $! >{DEVICE_DIR}/pid; }}")
    for _ in range(15):
        if running(serial, role):
            return
        time.sleep(0.15)
    raise RuntimeError(f"The {role} worker did not start\n{shell(serial, f'tail -n 12 {DEVICE_DIR}/log')}")


def start_pair(sony, shield):
    if shell(sony, f"test ! -f {DEVICE_DIR}/native-listener || echo native") == "native":
        shell(sony, f"sh {DEVICE_DIR}/boot")
        return
    host = shell(sony, f"cat {DESTINATION}")
    start(shield, "listen")
    if running(sony, "capture"):
        return
    for attempt in range(6):
        try:
            print(shell(sony, f"{COMMAND} probe {PEER} {shlex.quote(host)}"))
            break
        except RuntimeError:
            if attempt == 5:
                raise
            time.sleep(0.5)
    start(sony, "capture", host)


def install(sony, shield, host):
    if shell(sony, f"test ! -f {DEVICE_DIR}/native-listener || echo native") == "native":
        enable_boot(sony, shield, host)
        return
    with tempfile.TemporaryDirectory(prefix="watchtower-remote-") as temporary:
        dex = compile_remote(Path(temporary))
        for serial, role in ((sony, "capture"), (shield, "listen")):
            stop(serial, role)
            shell(serial, f"umask 077; mkdir -p {DEVICE_DIR}; chmod 700 {DEVICE_DIR}; rm -f {DEX}.next")
            run("adb", "-s", serial, "push", str(dex), f"{DEX}.next")
            shell(serial, f"chmod 400 {DEX}.next && mv -f {DEX}.next {DEX}")
        sony_cert, shield_cert = (shell(serial, f"{COMMAND} certificate") for serial in (sony, shield))
        for serial, certificate in ((sony, shield_cert), (shield, sony_cert)):
            if not base64.b64decode(certificate, validate=True):
                raise RuntimeError("The device did not return a valid pairing certificate")
            shell(serial, f"umask 077; cat >{PEER}.next && mv -f {PEER}.next {PEER}", certificate + "\n")
        shell(sony, f"umask 077; cat >{DESTINATION}.next && mv -f {DESTINATION}.next {DESTINATION}", host + "\n")
        shell(sony, f"rm -f {DEVICE_DIR}/native-listener")
    start_pair(sony, shield)


def pair_shield(serial, action, certificate=None):
    arguments = ["am", "broadcast", "--user", "0", "--receiver-foreground", "-f", "0x20", "-n", PAIRING,
                 "-a", f"{APP}.remote.{action}"]
    if certificate:
        arguments.extend(["--es", "certificate", certificate])
    answer = shell(serial, shlex.join(arguments))
    result = re.search(r'Broadcast completed: result=-1(?:, data="([^"\n]+)")?', answer)
    if not result:
        raise RuntimeError(f"The Watchtower app declined {action.lower()}\n{answer}")
    return result.group(1) or ""


def prepare_sony(sony, dex):
    shell(sony, f"umask 077; mkdir -p {DEVICE_DIR}; chmod 700 {DEVICE_DIR}; rm -f {DEX}.next")
    run("adb", "-s", sony, "push", str(dex), f"{DEX}.next")
    shell(sony, f"chmod 400 {DEX}.next && mv -f {DEX}.next {DEX}")


def write_device_file(serial, path, contents):
    shell(serial, f"umask 077; cat >{path}.next && mv -f {path}.next {path}", contents)


def enable_boot(sony, shield, host, dex=None, *, start_worker=True):
    if dex is None:
        with tempfile.TemporaryDirectory(prefix="watchtower-remote-") as temporary:
            enable_boot(sony, shield, host, compile_remote(Path(temporary)), start_worker=start_worker)
        return
    native_certificate = pair_shield(shield, "CERTIFICATE")
    if not base64.b64decode(native_certificate, validate=True):
        raise RuntimeError("The SHIELD app returned an invalid pairing certificate")
    previous_peer = shell(sony, f"cat {PEER} 2>/dev/null || true")
    previous_host = shell(sony, f"cat {DESTINATION} 2>/dev/null || true")
    previous_native = shell(sony, f"test ! -f {DEVICE_DIR}/native-listener || echo native") == "native"
    stop(sony, "capture")
    stop(shield, "listen")
    try:
        prepare_sony(sony, dex)
        sony_certificate = shell(sony, f"{COMMAND} certificate")
        pair_shield(shield, "PAIR", sony_certificate)
        write_device_file(sony, PEER, native_certificate + "\n")
        write_device_file(sony, DESTINATION, host + "\n")
        write_device_file(sony, f"{DEVICE_DIR}/boot", (ROOT / "boot").read_text())
        shell(sony, f"chmod 700 {DEVICE_DIR}/boot")
        for attempt in range(6):
            try:
                print(shell(sony, f"{COMMAND} probe {PEER} {shlex.quote(host)}"))
                break
            except RuntimeError:
                if attempt == 5:
                    raise
                time.sleep(0.5)
        shell(sony, f"touch {DEVICE_DIR}/native-listener")
        if start_worker:
            shell(sony, f"sh {DEVICE_DIR}/boot")
    except (OSError, RuntimeError, ValueError, subprocess.SubprocessError):
        if not previous_native:
            pair_shield(shield, "CLEAR")
            shell(sony, f"rm -f {DEVICE_DIR}/native-listener")
        if previous_peer and previous_host:
            write_device_file(sony, PEER, previous_peer + "\n")
            write_device_file(sony, DESTINATION, previous_host + "\n")
            start_pair(sony, shield)
        raise


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    verbs = parser.add_subparsers(dest="verb", required=True)
    for verb in ("deploy", "enable", "start", "status", "stop"):
        sub = verbs.add_parser(verb)
        sub.add_argument("sony", help="Sony ADB serial")
        sub.add_argument("shield", help="SHIELD ADB serial")
        if verb in ("deploy", "enable"):
            sub.add_argument("address", help="SHIELD LAN address reachable from the Sony")
    verbs.add_parser("test")
    args = parser.parse_args()
    if args.verb == "test":
        with tempfile.TemporaryDirectory(prefix="watchtower-remote-test-") as temporary:
            compile_remote(Path(temporary), test=True)
        return
    verify_devices(args.sony, args.shield)
    if args.verb == "deploy":
        install(args.sony, args.shield, args.address)
    elif args.verb == "enable":
        enable_boot(args.sony, args.shield, args.address)
    elif args.verb == "start":
        start_pair(args.sony, args.shield)
    elif args.verb == "stop":
        stop(args.sony, "capture")
        stop(args.shield, "listen")
    if args.verb != "stop":
        for serial, role in ((args.sony, "capture"), (args.shield, "listen")):
            if role == "listen" and shell(args.sony, f"test ! -f {DEVICE_DIR}/native-listener || echo native") == "native":
                print("listen: managed by the SHIELD Watchtower accessibility service")
                continue
            pid = running(serial, role)
            print(f"{role}: {'running (PID ' + pid + ')' if pid else 'stopped'}")
            print(shell(serial, f"tail -n 6 {DEVICE_DIR}/log 2>/dev/null || true"))


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, ValueError, subprocess.SubprocessError) as failure:
        sys.exit(str(failure))
