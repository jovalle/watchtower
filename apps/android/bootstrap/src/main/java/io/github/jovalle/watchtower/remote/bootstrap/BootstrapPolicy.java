package io.github.jovalle.watchtower.remote.bootstrap;

final class BootstrapPolicy {
    private BootstrapPolicy() {}

    static boolean validPairing(int port, String code) {
        return port > 0 && port <= 65535 && code != null && code.matches("[0-9]{6}");
    }

    static long retryDelay(int attempt) {
        if (attempt < 0 || attempt >= 10) return -1;
        return Math.min(60_000, 10_000L * attempt);
    }
}
