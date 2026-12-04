package io.github.jovalle.watchtower.remote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.KeyStore;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

public final class Main {
    private Main() { }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Exception failure) {
            System.err.println("Watchtower Remote: " + failure);
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Expected certificate, listen, capture, or probe");
        KeyStore identity = Link.identity();
        if ("certificate".equals(args[0]) && args.length == 1) {
            System.out.println(Link.certificate(identity));
            return;
        }
        if (args.length < 2) throw new IllegalArgumentException("Expected the paired device certificate path");
        Path peer = Paths.get(args[1]).toAbsolutePath();
        SSLContext context = Link.context(identity, peer);
        if ("probe".equals(args[0]) && args.length == 3) {
            try (Link connection = Link.connect(context, args[2])) {
                if (!connection.request(Link.PING)) throw new IOException("Paired SHIELD did not respond");
            }
            System.out.println("Paired SHIELD responded directly");
            return;
        }

        try (FileChannel lockFile = FileChannel.open(peer.resolveSibling("service.lock"),
                 StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock instance = lockFile.tryLock()) {
            if (instance == null) throw new IOException("Watchtower Remote is already running");
            Path ready = peer.resolveSibling("ready");
            Files.deleteIfExists(ready);
            Files.write(peer.resolveSibling("pid"),
                Integer.toString(android.os.Process.myPid()).getBytes(StandardCharsets.US_ASCII));
            Path stop = peer.resolveSibling("stop");
            if ("listen".equals(args[0]) && args.length == 2) {
                listen(context, stop);
            } else if ("capture".equals(args[0]) && args.length == 3) {
                capture(context, args[2], stop, ready);
            } else {
                throw new IllegalArgumentException("Invalid Watchtower Remote arguments");
            }
        }
    }

    private static void listen(SSLContext context, Path stop) throws IOException {
        try (SSLServerSocket listener = Link.listen(context)) {
            System.out.println("Listening for the paired Sony remote");
            listener.setSoTimeout(1000);
            String lastError = null;
            while (!Files.exists(stop)) {
                try (Link connection = Link.accept(listener)) {
                    connection.serve(Main::launch);
                } catch (java.net.SocketTimeoutException idle) {
                    // Poll for the local stop request when no client is connected.
                } catch (IOException failure) {
                    String error = failure.getClass().getSimpleName();
                    if (!error.equals(lastError)) System.err.println("Remote connection ended: " + error);
                    lastError = error;
                }
            }
        }
    }

    private static boolean launch(int action) throws IOException {
        String destination;
        switch (action) {
            case Link.WATCHTOWER: destination = "io.github.jovalle.watchtower.tv"; break;
            case Link.PLEX: destination = "com.plexapp.android"; break;
            default: return false;
        }
        String resolved = shell(1, "/system/bin/cmd", "package", "resolve-activity", "--brief", "--user", "current",
            "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LEANBACK_LAUNCHER", destination);
        String component = null;
        if (resolved != null) {
            for (String line : resolved.split("\\R")) {
                if (line.startsWith(destination + "/")) component = line;
            }
        }
        if (component == null) return false;
        String result = shell(1, "/system/bin/am", "start", "--user", "current",
            "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LEANBACK_LAUNCHER",
            "-f", "0x10200000", "-n", component);
        boolean accepted = result != null && !result.contains("Error:");
        System.out.println((accepted ? "Opened " : "Unable to open ") + destination);
        return accepted;
    }

    static String shell(int timeoutSeconds, String... command) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS) || process.exitValue() != 0) return null;
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            try (InputStream output = process.getInputStream()) {
                byte[] bytes = new byte[512];
                int count;
                while ((count = output.read(bytes)) != -1) response.write(bytes, 0, count);
            }
            return new String(response.toByteArray(), StandardCharsets.UTF_8);
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            process.destroy();
        }
    }

    private static void capture(SSLContext context, String host, Path stop, Path ready) throws InterruptedException {
        String lastError = null;
        while (!Files.exists(stop)) {
            try (Link connection = Link.connect(context, host)) {
                if (!connection.request(Link.PING)) throw new IOException("Paired SHIELD did not respond");
                runCapture(connection, stop, ready);
                lastError = null;
            } catch (Exception failure) {
                String error = failure.toString();
                if (!error.equals(lastError)) System.err.println("Input capture paused: " + error);
                lastError = error;
            }
            Thread.interrupted();
            if (!Files.exists(stop)) Thread.sleep(1500);
        }
    }

    private static void runCapture(Link connection, Path stop, Path ready) throws Exception {
        Thread capture = Thread.currentThread();
        Thread heartbeat = new Thread(() -> {
            try {
                while (!Files.exists(stop)) {
                    Thread.sleep(1500);
                    if (!connection.request(Link.PING)) throw new IOException("Paired SHIELD did not respond");
                }
                capture.interrupt();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (IOException lost) {
                capture.interrupt();
            }
        }, "Watchtower Remote Heartbeat");
        heartbeat.setDaemon(true);
        heartbeat.start();
        try {
            Display display = new Display();
            Capture.run(ready, action -> {
                boolean opened = connection.request(action);
                if (opened) display.selectShield();
                return opened;
            });
        } finally {
            heartbeat.interrupt();
            connection.close();
            Thread.interrupted();
            heartbeat.join(2500);
        }
    }
}
