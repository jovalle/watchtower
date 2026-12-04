package io.github.jovalle.watchtower.remote;

final class CaptureTest {
    public static void main(String[] args) {
        check(Capture.shortcut(0x247, 0xc0547) == 1, "Sony Netflix");
        check(Capture.shortcut(0x1f0, 0xc04f0) == 2, "Sony BRAVIA CORE");
        check(Capture.shortcut(0x247, 0xc0533) == 0, "different use of the same Linux key");
        check(Capture.shortcut(0x233, 0xc0533) == 0, "input selection stays native");
        check(Capture.shortcut(0x1f0, 0) == 0, "BRAVIA CORE needs its scan usage");

        Capture.Press press = new Capture.Press(25, 100);
        check(press.nextRepeat(599) == 0, "tap must not repeat");
        check(press.nextRepeat(600) == 1, "first hold repeat");
        check(press.nextRepeat(649) == 0, "50 ms cadence");
        check(press.nextRepeat(680) == 2, "late scheduler");
        check(press.nextRepeat(681) == 0, "no catch-up burst");
        check(press.nextRepeat(15100) == 0, "bounded missed-release protection");

        String input = "CEC: logical_address: 0x04 device_type: 4 cec_version: 5 display_name: SHIELD power_status: 0";
        check(Display.shieldToSelect("mActiveSource: (0x00, 0x0000)\n" + input) == 4, "switch from Sony to SHIELD");
        check(Display.shieldToSelect("mActiveSource: (0x04, 0x3200)\n" + input) == -1, "keep the current SHIELD input");
        check(Display.shieldToSelect(input + "\n" + input) == -1, "skip ambiguous SHIELD devices");
        check(Display.shieldToSelect(input.replace("display_name: SHIELD", "display_name: Other")) == -1,
            "skip other playback devices");
    }

    private static void check(boolean result, String description) {
        if (!result) throw new AssertionError(description);
    }
}
