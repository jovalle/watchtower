"""Print the coordinates of the Google TV Device Lock setup's opt-out button."""

import re
import sys
import xml.etree.ElementTree as ET


def skip_button(root):
    launcher = "com.google.android.apps.tv.launcherx"
    nodes = [node for node in root.iter("node") if node.get("package") == launcher]
    labels = {node.get("text", "").strip().casefold() for node in nodes}
    if not {"set up device lock", "set up pin"}.issubset(labels):
        return None

    buttons = [
        node for node in nodes
        if node.get("text", "").strip().casefold() == "not now"
        and node.get("enabled") == "true"
    ]
    if len(buttons) != 1:
        return None

    bounds = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", buttons[0].get("bounds", ""))
    if bounds is None:
        return None
    left, top, right, bottom = map(int, bounds.groups())
    if left < right and top < bottom:
        return (left + right) // 2, (top + bottom) // 2
    return None


if __name__ == "__main__":
    try:
        button = skip_button(ET.parse(sys.stdin).getroot())
    except ET.ParseError:
        button = None
    if button:
        print(*button)
