package io.github.jovalle.watchtower.remote;

import android.os.Process;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Capture {
    private static final String NAME = "SONY TV VRC 001";
    private static final String PORT = "watchtower-remote";
    private static final int EVIOCGRAB = 0x40044590;
    private static final long VOLUME_DEADLINE_MS = 15_000;
    private static final Pattern DEVICE = Pattern.compile("^add device \\d+: (/dev/input/event\\d+)$");
    private static final Pattern CAPABILITY = Pattern.compile("^\\s*(KEY|REL|ABS|MSC) \\([0-9a-f]{4}\\):\\s*(.*)$");
    private static final Pattern AXIS = Pattern.compile(
        "([0-9a-f]{4})\\s*: value (-?\\d+), min (-?\\d+), max (-?\\d+), fuzz (\\d+), flat (\\d+), resolution (\\d+)");

    @FunctionalInterface
    interface Forwarder {
        boolean launch(int target) throws IOException;
    }

    private Capture() {}

    static void run(Path ready, Forwarder forwarder) throws Exception {
        Device physical = findDevice(true);
        if (physical == null) throw new IOException("Sony Bluetooth remote is unavailable");
        Volume volume = new Volume();
        Method ioctl = Os.class.getMethod("ioctlInt", FileDescriptor.class, int.class);
        try (Passthrough passthrough = new Passthrough(physical)) {
            try (FileInputStream input = new FileInputStream(physical.path)) {
                Device current = findDevice(true);
                if (current == null || !current.path.equals(physical.path)) return;
                ioctl.invoke(null, input.getFD(), EVIOCGRAB);
                Files.createFile(ready);
                System.out.println("Sony remote captured");
                read(input, passthrough, volume, forwarder);
            } finally {
                try {
                    volume.release();
                } finally {
                    Files.deleteIfExists(ready);
                }
            }
        }
    }

    static int shortcut(int code, int usage) {
        if (code == 0x247 && usage == 0xc0547) return 1;
        if (code == 0x1f0 && usage == 0xc04f0) return 2;
        return 0;
    }

    private static void read(FileInputStream input, Passthrough passthrough, Volume volume,
                             Forwarder forwarder) throws Exception {
        StructPollfd fd = new StructPollfd();
        fd.fd = input.getFD();
        fd.events = (short) OsConstants.POLLIN;
        StructPollfd[] descriptors = {fd};
        int offset = Process.is64Bit() ? 16 : 8;
        byte[] record = new byte[offset + 8];
        ByteBuffer event = ByteBuffer.wrap(record).order(ByteOrder.nativeOrder());
        Set<Integer> pressedShortcuts = new HashSet<>();
        int usage = 0;
        while (!Thread.currentThread().isInterrupted()) {
            passthrough.requireAvailable();
            if (Os.poll(descriptors, volume.pollTimeout()) > 0) {
                if ((fd.revents & (OsConstants.POLLHUP | OsConstants.POLLERR | OsConstants.POLLNVAL)) != 0) return;
                if ((fd.revents & OsConstants.POLLIN) != 0) {
                    if (input.read(record) != record.length) return;
                    int type = Short.toUnsignedInt(event.getShort(offset));
                    int code = Short.toUnsignedInt(event.getShort(offset + 2));
                    int value = event.getInt(offset + 4);
                    if (type == 0 && code == 3) throw new IOException("Sony input queue overran");
                    if (type == 4 && code == 4) {
                        usage = value;
                    } else if (type == 1) {
                        int target = shortcut(code, usage);
                        if (pressedShortcuts.contains(code)) {
                            if (value == 0) pressedShortcuts.remove(code);
                        } else if (target != 0) {
                            if (value == 1 && !forwarder.launch(target)) {
                                throw new IOException("SHIELD declined the shortcut");
                            }
                            if (value == 1) pressedShortcuts.add(code);
                        } else if (code == 114 || code == 115) {
                            volume.accept(code == 114 ? KeyEvent.KEYCODE_VOLUME_DOWN : KeyEvent.KEYCODE_VOLUME_UP,
                                value);
                        } else {
                            if (usage != 0) passthrough.add(4, 4, usage);
                            passthrough.add(type, code, value);
                        }
                        usage = 0;
                    } else if (type == 0 && code == 0) {
                        usage = 0;
                        passthrough.flushFrame();
                    } else {
                        passthrough.add(type, code, value);
                    }
                }
            }
            volume.tick();
        }
    }

    static final class Press {
        final int key;
        final long down;
        private long next;
        private int repeats;

        Press(int key, long down) {
            this.key = key;
            this.down = down;
            next = down + 500;
        }

        int nextRepeat(long now) {
            if (now < next || now - down >= VOLUME_DEADLINE_MS) return 0;
            next = now + 50;
            return ++repeats;
        }
    }

    private static final class Volume {
        private final Object manager;
        private final Method inject;
        private Press press;

        Volume() throws ReflectiveOperationException {
            Class<?> input = Class.forName("android.hardware.input.InputManagerGlobal");
            manager = input.getMethod("getInstance").invoke(null);
            inject = input.getMethod("injectInputEvent", InputEvent.class, int.class);
        }

        void accept(int key, int value) throws ReflectiveOperationException, IOException {
            if (value == 1) {
                if (press != null && press.key == key) return;
                release();
                press = new Press(key, SystemClock.uptimeMillis());
                emit(KeyEvent.ACTION_DOWN, press, 0);
            } else if (value == 0 && press != null && press.key == key) {
                release();
            }
        }

        void tick() throws ReflectiveOperationException, IOException {
            if (press == null) return;
            long now = SystemClock.uptimeMillis();
            if (now - press.down >= VOLUME_DEADLINE_MS) {
                release();
                return;
            }
            int count = press.nextRepeat(now);
            if (count != 0) emit(KeyEvent.ACTION_DOWN, press, count);
        }

        int pollTimeout() {
            if (press == null) return 20;
            long deadline = Math.min(press.next, press.down + VOLUME_DEADLINE_MS);
            return (int) Math.max(0, Math.min(20, deadline - SystemClock.uptimeMillis()));
        }

        void release() throws ReflectiveOperationException, IOException {
            if (press == null) return;
            Press current = press;
            press = null;
            emit(KeyEvent.ACTION_UP, current, 0);
        }

        private void emit(int action, Press current, int repeats) throws ReflectiveOperationException, IOException {
            KeyEvent key = new KeyEvent(current.down, SystemClock.uptimeMillis(), action, current.key,
                repeats, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, 0x301);
            if (!(boolean) inject.invoke(manager, key, 0)) throw new IOException("Android rejected volume replay");
        }
    }

    private static Device findDevice(boolean physical) throws IOException, InterruptedException {
        java.lang.Process process = new ProcessBuilder("/system/bin/getevent", "-ip")
            .redirectError(new File("/dev/null")).start();
        StringBuilder section = new StringBuilder();
        String path = "";
        Device result = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                process.getInputStream(), StandardCharsets.US_ASCII))) {
            for (String line; (line = reader.readLine()) != null;) {
                Matcher header = DEVICE.matcher(line);
                if (header.matches()) {
                    if (matches(section.toString(), physical)) {
                        if (result != null) throw new IOException("Multiple matching Sony input devices");
                        result = new Device(path, section.toString());
                    }
                    path = header.group(1);
                    section.setLength(0);
                } else {
                    section.append(line).append('\n');
                }
            }
            if (matches(section.toString(), physical)) {
                if (result != null) throw new IOException("Multiple matching Sony input devices");
                result = new Device(path, section.toString());
            }
            if (process.waitFor() != 0) throw new IOException("Could not enumerate Android input devices");
            return result;
        } finally {
            process.destroy();
        }
    }

    private static boolean matches(String section, boolean physical) {
        return section.contains("name:     \"" + NAME + "\"")
            && section.contains("vendor    054c") && section.contains("product   0eae")
            && (physical ? section.contains("bus:      0005") : section.contains("location: \"" + PORT + "\""));
    }

    private static final class Device {
        final String path;
        final String details;

        Device(String path, String details) {
            this.path = path;
            this.details = details;
        }

        String registration() {
            StringJoiner events = new StringJoiner(",");
            StringJoiner controls = new StringJoiner(",");
            StringJoiner axes = new StringJoiner(",");
            String control = "";
            StringJoiner codes = new StringJoiner(",");
            for (String line : details.split("\\n")) {
                Matcher matcher = CAPABILITY.matcher(line);
                String values;
                if (matcher.matches()) {
                    addControl(controls, control, codes);
                    control = matcher.group(1);
                    codes = new StringJoiner(",");
                    events.add(control.equals("KEY") ? "1" : control.equals("REL") ? "2" :
                        control.equals("ABS") ? "3" : "4");
                    values = matcher.group(2).trim();
                } else {
                    values = line.trim();
                }
                if (control.equals("ABS")) {
                    Matcher axis = AXIS.matcher(values);
                    if (axis.matches()) {
                        String code = Integer.toString(Integer.parseInt(axis.group(1), 16));
                        codes.add(code);
                        axes.add("{\"code\":" + code + ",\"info\":{\"value\":" + axis.group(2)
                            + ",\"minimum\":" + axis.group(3) + ",\"maximum\":" + axis.group(4)
                            + ",\"fuzz\":" + axis.group(5) + ",\"flat\":" + axis.group(6)
                            + ",\"resolution\":" + axis.group(7) + "}}");
                    }
                } else if (!control.isEmpty() && values.matches("[0-9a-f]{4}(\\s+[0-9a-f]{4})*")) {
                    for (String code : values.split("\\s+")) codes.add(Integer.toString(Integer.parseInt(code, 16)));
                }
            }
            addControl(controls, control, codes);
            return "{\"id\":1,\"command\":\"register\",\"name\":\"" + NAME
                + "\",\"vid\":1356,\"pid\":3758,\"bus\":\"usb\",\"port\":\"" + PORT
                + "\",\"configuration\":[{\"type\":100,\"data\":[" + events + "]}," + controls
                + "],\"abs_info\":[" + axes + "]}";
        }

        private static void addControl(StringJoiner controls, String control, StringJoiner codes) {
            if (codes.length() == 0) return;
            int type = control.equals("KEY") ? 101 : control.equals("REL") ? 102 :
                control.equals("ABS") ? 103 : 104;
            controls.add("{\"type\":" + type + ",\"data\":[" + codes + "]}");
        }
    }

    private static final class Passthrough implements AutoCloseable {
        final java.lang.Process process;
        private final BufferedWriter writer;
        private final StringBuilder frame = new StringBuilder();
        private final File node;
        private long recheck;

        Passthrough(Device physical) throws IOException, InterruptedException {
            // The Sony name selects the OEM key layout. The virtual USB bus keeps it out of capture.
            process = new ProcessBuilder("/system/bin/uinput", "-")
                .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.US_ASCII));
            try {
                send(physical.registration());
                for (int attempt = 0; attempt < 20 && process.isAlive(); attempt++) {
                    Device virtual = findDevice(false);
                    if (virtual != null) {
                        node = new File(virtual.path);
                        return;
                    }
                    Thread.sleep(75);
                }
                throw new IOException("Android did not register Sony remote passthrough");
            } catch (IOException | InterruptedException e) {
                close();
                throw e;
            }
        }

        void requireAvailable() throws IOException {
            if (!process.isAlive()) throw new IOException("Sony remote passthrough stopped");
            long now = SystemClock.uptimeMillis();
            if (now >= recheck) {
                if (!node.exists()) throw new IOException("Sony remote passthrough disconnected");
                recheck = now + 500;
            }
        }

        void add(int type, int code, int value) {
            frame.append(type).append(',').append(code).append(',').append(value).append(',');
        }

        void flushFrame() throws IOException {
            if (frame.length() == 0) return;
            send("{\"id\":1,\"command\":\"inject\",\"events\":[" + frame + "0,0,0]}");
            frame.setLength(0);
        }

        private void send(String command) throws IOException {
            writer.write(command);
            writer.newLine();
            writer.flush();
        }

        @Override public void close() throws IOException {
            try {
                writer.close();
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                process.destroyForcibly();
            }
        }
    }
}
