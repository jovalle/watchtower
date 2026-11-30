"""Exercise Watch Together with one physical Android TV and one Android phone."""
import argparse
from dataclasses import dataclass
import re
import shlex
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


class SuiteError(Exception):
    pass


class MissingHierarchy(SuiteError):
    pass


PACKAGE = "io.github.jovalle.watchtower.tv"
ROOM_CODE = re.compile(r"[A-Z2-9]{3}-[A-Z2-9]{3}")
CHAT = re.compile(r"Room Chat(?: \(\d+\))?")
CONTROLS = "Host Only Controls"
AUTOPLAY = "Autoplay Next Episode in Room"
VISIBILITY = re.compile(r"Open to Everyone on .+")
DUMP = """
dump=$(mktemp /data/local/tmp/watchtower-ui.XXXXXX) || exit 1
trap 'rm "$dump"' EXIT
uiautomator dump "$dump" >/dev/null && cat "$dump"
"""


def adb(*args, timeout=6):
    return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)


@dataclass(frozen=True)
class Device:
    name: str
    serial: str
    package: str

    @property
    def label(self):
        return f"{self.name} ({self.serial})"

    def command(self, *args, timeout=6):
        try:
            result = adb("-s", self.serial, *args, timeout=timeout)
        except subprocess.TimeoutExpired as error:
            raise SuiteError(f"{self.label} is unreachable or did not respond to ADB within {timeout}s.") from error
        if result.returncode:
            raise SuiteError(f"{self.label} did not complete the requested ADB action. Check that it is reachable.")
        return result.stdout

    def shell(self, *args, timeout=6):
        return self.command("shell", *args, timeout=timeout)

    def key(self, *keys):
        self.shell("input", "keyevent", *keys)

    def launch(self, link=None):
        self.key("KEYCODE_WAKEUP")
        args = ["am", "start", "-W", "-n", f"{self.package}/{PACKAGE}.MainActivity"]
        if link:
            args.extend(["-a", "android.intent.action.VIEW", "-d", shlex.quote(link)])
        if "Status: ok" not in self.shell(*args, timeout=12):
            raise SuiteError(f"{self.label} could not open Watchtower.")

    def screen(self):
        xml = self.command("exec-out", DUMP, timeout=14)
        try:
            return Screen(ET.fromstring(xml), self.package)
        except ET.ParseError as error:
            raise MissingHierarchy(f"{self.label} did not return a UI hierarchy. Check that it is awake and unlocked.") from error

    def wait(self, predicate, description, timeout=22):
        def probe():
            try:
                return predicate(self.screen())
            except MissingHierarchy:
                self.key("KEYCODE_WAKEUP")
                return None

        return wait_until(probe, f"{self.label}: {description}", timeout)

    def tap(self, node):
        x1, y1, x2, y2 = bounds(node)
        self.shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))

    def click(self, label):
        self.tap(self.wait(lambda screen: screen.action(label), f"find {display(label)}"))

    def see(self, *labels):
        return self.wait(lambda screen: screen if all(screen.find(label) is not None for label in labels) else None,
                         f"show {', '.join(map(display, labels))}")

    def media(self):
        sessions = self.shell("dumpsys", "media_session")
        states = {}
        package = None
        for line in sessions.splitlines():
            match = re.search(r"^\s*package=([\w.]+)", line)
            if match:
                package = match[1]
            match = re.search(r"state=PlaybackState \{state=(?:[A-Z_]+\()?(\d+)\)?, position=(-?\d+)", line)
            if package and match:
                states.setdefault(package, []).append(tuple(map(int, match.groups())))
                package = None
        return states


def bounds(node):
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds", "")))) or (0, 0, 0, 0)


def display(label):
    return label.pattern if isinstance(label, re.Pattern) else label


class Screen:
    def __init__(self, root, package):
        self.parents = {child: parent for parent in root.iter() for child in parent}
        self.nodes = [node for node in root.iter("node") if node.get("package") == package and self.visible(node)]

    @staticmethod
    def visible(node):
        x1, y1, x2, y2 = bounds(node)
        return x2 > x1 and y2 > y1

    @staticmethod
    def names(node):
        return tuple(filter(None, (node.get("text"), node.get("content-desc"), node.get("hint"))))

    def matches(self, label):
        for node in self.nodes:
            if any(label.fullmatch(name) if isinstance(label, re.Pattern) else name == label for name in self.names(node)):
                yield node

    def find(self, label):
        return next(self.matches(label), None)

    def ancestor(self, node, attribute):
        while node is not None:
            if node.get(attribute) == "true" and node.get("enabled") != "false":
                return node
            node = self.parents.get(node)
        return None

    def action(self, label, text_only=False):
        for node in self.matches(label):
            if text_only and node.get("text") != label:
                continue
            action = self.ancestor(node, "clickable")
            if action is not None and self.visible(action):
                return action
        return None

    def switch(self, label, checked):
        for node in self.matches(label):
            switch = self.ancestor(node, "checkable")
            if switch is not None and (switch.get("checked") == "true") == checked:
                return switch
        return None

    def edit(self):
        return next((node for node in self.nodes if node.get("class") == "android.widget.EditText"), None)


def wait_until(probe, description, timeout):
    deadline = time.monotonic() + timeout
    while True:
        result = probe()
        if result is not None and result is not False:
            return result
        if time.monotonic() >= deadline:
            raise SuiteError(f"Timed out waiting to {description}.")
        time.sleep(0.25)


def preflight(tv, phone):
    if tv.serial == phone.serial:
        raise SuiteError("Select distinct physical devices for the TV and phone.")
    try:
        inventory = adb("devices", "-l")
    except subprocess.TimeoutExpired as error:
        raise SuiteError("ADB did not return a connected-device inventory.") from error
    if inventory.returncode:
        raise SuiteError("ADB did not return a connected-device inventory.")
    states = {}
    for line in inventory.stdout.splitlines():
        columns = line.split()
        if len(columns) >= 2 and columns[0] != "List" and not line.startswith("*"):
            states[columns[0]] = columns[1]
    problems = []
    for device in (tv, phone):
        state = states.get(device.serial, "missing")
        if state != "device":
            problems.append(f"{device.label} is {state} in ADB.")
    if problems:
        raise SuiteError(" ".join(problems))

    versions = []
    for device in (tv, phone):
        try:
            virtual = device.shell("getprop", "ro.kernel.qemu").strip() == "1"
            booted = device.shell("getprop", "sys.boot_completed").strip() == "1"
        except SuiteError as error:
            raise SuiteError(f"{device.label} is unreachable over ADB.") from error
        if device.serial.startswith("emulator-") or virtual:
            raise SuiteError(f"{device.label} must be a physical device.")
        if not booted:
            raise SuiteError(f"{device.label} has not finished booting.")
        features = device.shell("pm", "list", "features").splitlines()
        is_tv = "feature:android.software.leanback" in features
        if is_tv != (device == tv):
            expected = "Android TV" if device == tv else "Android phone"
            raise SuiteError(f"{device.label} must be an {expected}.")
        packages = device.shell("pm", "list", "packages", device.package).splitlines()
        if f"package:{device.package}" not in packages:
            raise SuiteError(f"{device.label} has no installed {device.package} APK.")
        details = device.shell("dumpsys", "package", device.package)
        version = re.search(r"^\s+versionName=(\S+)", details, re.MULTILINE)
        if version is None:
            raise SuiteError(f"{device.label} did not report an installed Watchtower version.")
        versions.append(version[1])
    for device, version in zip((tv, phone), versions):
        print(f"{device.label}: {version}", flush=True)


def open_tv_room_browser(tv):
    for _ in range(7):
        try:
            screen = tv.screen()
        except MissingHierarchy:
            tv.key("KEYCODE_WAKEUP", "KEYCODE_BACK")
            continue
        if screen.find("Join by 6-Character Code") is not None or screen.find("Room Options") is not None:
            return screen
        watch_together = screen.action("Watch Together", text_only=True)
        if watch_together is not None and screen.action("Home", text_only=True) is not None:
            tv.tap(watch_together)
            return tv.wait(
                lambda view: view if view.find("Join by 6-Character Code") is not None or view.find("Room Options") is not None else None,
                "open the Watch Together room browser",
            )
        tv.key("KEYCODE_BACK")
    raise SuiteError(f"{tv.label} could not reach the Watch Together room browser.")


def open_phone_join(phone):
    screen = phone.screen()
    if screen.find("Room Code") is None and screen.find("The host ended the room.") is not None:
        phone.key("KEYCODE_BACK")
        screen = phone.wait(
            lambda view: view if any(view.find(label) is not None for label in ("Room Code", "Join by Code", "Activity")) else None,
            "return from the ended room",
        )
    if screen.find("Room Code") is None:
        if screen.action("Join by Code") is None:
            phone.click("Activity")
        phone.click("Join by Code")
    phone.see("Room Code", "Join Room")


def type_in_field(device, value, previous=""):
    field = device.wait(lambda screen: screen.edit(), "show the text field")
    device.tap(field)
    if previous:
        device.key("KEYCODE_MOVE_END", *(["KEYCODE_DEL"] * len(previous)))
    # Compose can miss characters sent as one ADB input event on physical Android devices.
    if not re.fullmatch(r"[A-Za-z0-9]+", value):
        raise SuiteError("Only alphanumeric test input is supported.")
    device.shell(f'for c in {" ".join(value)}; do input text "$c"; sleep 0.14; done', timeout=10)
    device.key("KEYCODE_BACK")


def join_phone(phone, code, host, guest, *, enter_code):
    if enter_code:
        field = phone.wait(lambda screen: screen.edit(), "show the room code field")
        type_in_field(phone, code, field.get("text", "") if field.get("text") != "Room Code" else "")
        phone.see(code)
    phone.click("Join Room")
    phone.see(f"{host} · Host", guest, "Get Ready to Watch")


def player_state(device, expected):
    return next((position for state, position in device.media().get(device.package, []) if state == expected), None)


def wait_playback(tv, phone, expected, description):
    def positions():
        pair = (player_state(tv, expected), player_state(phone, expected))
        return pair if None not in pair else None

    return wait_until(positions, description, 28)


def end_test_room(tv, room_code):
    tv.key("KEYCODE_WAKEUP")
    screen = open_tv_room_browser(tv)
    if screen.find("Join by 6-Character Code") is not None:
        return False
    if screen.find(room_code) is None:
        raise SuiteError("Could not confirm the test room before ending it.")
    if screen.action("End Room") is None:
        if screen.action("Close Chat") is not None:
            tv.click("Close Chat")
        tv.click("Room Options")
        tv.click("End Room")
    else:
        tv.tap(screen.action("End Room"))
    tv.see("End Watch Together?")
    tv.click("End Room")
    tv.see("Join by 6-Character Code")
    return True


def cleanup_room(tv, phone, room_code, guest):
    try:
        if end_test_room(tv, room_code):
            return
    except SuiteError:
        pass

    screen = phone.screen()
    if screen.find("The host ended the room.") is not None:
        return
    if screen.action("Return to Lobby") is not None:
        phone.tap(screen.action("Return to Lobby"))
    elif screen.find("Room Options") is None:
        phone.key("KEYCODE_BACK")
    phone.see("Room Options", f"{guest} · Host", room_code)
    phone.click("Room Options")
    phone.click("End Room for Everyone")
    phone.see("End Room for Everyone?")
    phone.click("End Room for Everyone")
    phone.see("The host ended the room.")


def run_watch_together(tv, phone, args):
    for device in (tv, phone):
        if any(state in {3, 6} for sessions in device.media().values() for state, _ in sessions):
            raise SuiteError(f"{device.label} is already playing or buffering media.")
    tv.launch()
    phone.launch()
    if open_tv_room_browser(tv).find("Room Options") is not None:
        raise SuiteError(f"{tv.label} already has an open Watch Together room.")
    open_phone_join(phone)
    tv.launch(f"watchtower://media/{args.rating_key}?server={args.server_id}&action=details")
    tv.see(args.title, args.host, "Watch Together")
    tv.click("Watch Together")
    room_code = None
    try:
        stage = tv.see("Start Watching Now", "Room Options", ROOM_CODE)
        code_node = stage.find(ROOM_CODE)
        room_code = next(name for name in stage.names(code_node) if ROOM_CODE.fullmatch(name))
        tv.click(CHAT)
        tv.see("Close Chat", "Participants")
        join_phone(phone, room_code.replace("-", ""), args.host, args.guest, enter_code=True)
        tv.see("Close Chat", "Participants", args.guest)
        print("PASS Room Chat stayed open while the guest joined.", flush=True)
        tv.click("Close Chat")
        phone.click("Room Options")
        phone.click("Leave Room")
        phone.see("You left the room.")
        tv.wait(lambda screen: screen if screen.find(args.guest) is None and screen.find(room_code) is not None else None,
                "show the host's room after the guest leaves")
        join_phone(phone, room_code.replace("-", ""), args.host, args.guest, enter_code=False)
        print("PASS Guest left and rejoined the same room by code.", flush=True)

        tv.click("Room Options")
        for label in (CONTROLS, AUTOPLAY):
            switch = tv.wait(lambda screen: screen.switch(label, False), f"show {label} off")
            tv.tap(switch)
            tv.wait(lambda screen: screen.switch(label, True), f"show {label} on")
        tv.wait(lambda screen: screen.switch(VISIBILITY, False), "show the test room is private")
        tv.key("KEYCODE_BACK")
        phone.click("Get Ready to Watch")
        tv.see("Ready")
        tv.click("Start Watching Now")
        started = wait_playback(tv, phone, 3, "start playback on both clients from one host press")

        def advanced():
            current = (player_state(tv, 3), player_state(phone, 3))
            return None not in current and all(after > before for before, after in zip(started, current))

        wait_until(advanced, "advance playback on both clients", 14)
        phone.key("KEYCODE_MEDIA_PAUSE")
        observation_end = time.monotonic() + 1.5
        while True:
            if player_state(tv, 3) is None or player_state(phone, 3) is None:
                raise SuiteError("Playback stopped after the guest's pause in host-only mode.")
            if time.monotonic() >= observation_end:
                break
            time.sleep(0.25)
        tv.key("KEYCODE_MEDIA_PAUSE")
        wait_playback(tv, phone, 2, "pause both players from the host")
        print("PASS One press started both players. Host-only mode and shared pause worked.", flush=True)

        tv.key("KEYCODE_WAKEUP", "KEYCODE_BACK")
        tv.see("Return to Player", room_code)
        tv.click("Room Options")
        for label in (CONTROLS, AUTOPLAY):
            tv.wait(lambda screen: screen.switch(label, True), f"retain {label} after returning from the player")
        tv.wait(lambda screen: screen.switch(VISIBILITY, False), "retain private room visibility")
        print("PASS Room options retained their values after returning from playback.", flush=True)
        if not end_test_room(tv, room_code):
            raise SuiteError("The TV lost the host role before ending the test room.")
        room_code = None
        phone.see("The host ended the room.")
        print("PASS Host ended the room and the phone displayed the end notice.", flush=True)
    finally:
        if room_code is not None:
            try:
                cleanup_room(tv, phone, room_code, args.guest)
            except SuiteError as error:
                print(f"Cleanup failed: {error}", file=sys.stderr)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tv", required=True, help="ADB serial for the physical Android TV")
    parser.add_argument("--phone", required=True, help="ADB serial for the physical Android phone")
    parser.add_argument("--tv-package", default=f"{PACKAGE}.debug")
    parser.add_argument("--phone-package", default=PACKAGE)
    parser.add_argument("--check", action="store_true", help="Check both devices and report APK versions without opening the app")
    parser.add_argument("--rating-key", help="Plex rating key for a test title accessible by both profiles")
    parser.add_argument("--server-id", help="Plex machine identifier, required for the Watchtower media link")
    parser.add_argument("--title", default="Team Thor", help="Expected title shown on the TV")
    parser.add_argument("--host", default="jayroglyph", help="Expected host profile already signed in on the TV")
    parser.add_argument("--guest", default="Guest", help="Expected guest profile already signed in on the phone")
    args = parser.parse_args()
    for package in (args.tv_package, args.phone_package):
        if not re.fullmatch(r"[a-zA-Z][\w.]+", package):
            parser.error("Invalid Android package name.")
    tv = Device("TV", args.tv, args.tv_package)
    phone = Device("Phone", args.phone, args.phone_package)
    try:
        preflight(tv, phone)
        if not args.check:
            if not re.fullmatch(r"[0-9]{1,12}", args.rating_key or "") or not re.fullmatch(r"[A-Za-z0-9_-]+", args.server_id or ""):
                parser.error("A valid --rating-key and --server-id are required for device tests.")
            run_watch_together(tv, phone, args)
    except (SuiteError, FileNotFoundError, KeyboardInterrupt) as error:
        print(f"ERROR: {error or 'Interrupted'}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
