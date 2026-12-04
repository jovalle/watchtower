package io.github.jovalle.watchtower.remote;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Display {
    private static final Pattern SHIELD = Pattern.compile(
        "(?m)^\\s*CEC:\\s*logical_address: 0x([0-9a-fA-F]{2})\\s+device_type: 4\\b[^\\r\\n]*?\\bdisplay_name: SHIELD(?:\\s|$)");
    private static final Pattern ACTIVE = Pattern.compile("mActiveSource: \\(0x([0-9a-fA-F]{2}),");
    private final AtomicBoolean selecting = new AtomicBoolean();

    void selectShield() {
        if (!selecting.compareAndSet(false, true)) return;
        Thread worker = new Thread(() -> {
            try {
                String state = Main.shell(2, "/system/bin/sh", "-c",
                    "/system/bin/dumpsys hdmi_control | /system/bin/grep -E 'mActiveSource:|display_name: SHIELD'");
                if (state == null) return;
                int destination = shieldToSelect(state);
                if (destination >= 0) {
                    Main.shell(4, "/system/bin/cmd", "hdmi_control", "deviceselect", Integer.toString(destination));
                }
            } catch (IOException failure) {
                System.err.println("Unable to select the SHIELD input: " + failure.getClass().getSimpleName());
            } finally {
                selecting.set(false);
            }
        }, "Watchtower SHIELD Input");
        worker.setDaemon(true);
        worker.start();
    }

    static int shieldToSelect(String state) {
        Matcher shields = SHIELD.matcher(state);
        if (!shields.find()) return -1;
        int destination = Integer.parseInt(shields.group(1), 16);
        if ((destination != 4 && destination != 8 && destination != 11) || shields.find()) return -1;
        Matcher active = ACTIVE.matcher(state);
        if (active.find() && Integer.parseInt(active.group(1), 16) == destination) return -1;
        return destination;
    }
}
