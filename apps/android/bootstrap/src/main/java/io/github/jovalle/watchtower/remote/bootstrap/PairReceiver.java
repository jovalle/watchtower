package io.github.jovalle.watchtower.remote.bootstrap;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PairReceiver extends BroadcastReceiver {
    public static final String ACTION = "io.github.jovalle.watchtower.remote.bootstrap.PAIR";
    private static final String STATUS = "io.github.jovalle.watchtower.remote.bootstrap.STATUS";
    private static final String START = "io.github.jovalle.watchtower.remote.bootstrap.START";
    private static final AtomicBoolean PAIRING = new AtomicBoolean();

    @Override public void onReceive(Context context, Intent intent) {
        if (!isOrderedBroadcast() || !Bootstrap.supported(context)) return;
        String action = intent.getAction();
        if (STATUS.equals(action) || START.equals(action)) {
            SharedPreferences settings = Bootstrap.settings(context);
            boolean paired = settings.getBoolean(Bootstrap.PAIRED, false);
            if (START.equals(action) && paired && Bootstrap.hasPermission(context)) {
                Bootstrap.optIn(context, true);
            }
            String status = !Bootstrap.hasPermission(context) ? "needs-permission"
                : !paired ? "needs-pairing"
                : !Bootstrap.enabled(context) ? "disabled"
                : settings.getString(Bootstrap.STATUS, "waiting");
            setResult(Activity.RESULT_OK, status, null);
            return;
        }
        if (!ACTION.equals(action)) return;
        int port = intent.getIntExtra("port", 0);
        String code = intent.getStringExtra("code");
        if (!BootstrapPolicy.validPairing(port, code)) return;
        PendingResult result = goAsync();
        begin(context, port, code, intent.getBooleanExtra("enable", false), result::finish);
    }

    static void begin(Context context, int port, String code, boolean enable, Runnable finished) {
        if (!BootstrapPolicy.validPairing(port, code)
            || !Bootstrap.supported(context) || !PAIRING.compareAndSet(false, true)) {
            finished.run();
            return;
        }
        Context app = context.getApplicationContext();
        AtomicBoolean completed = new AtomicBoolean();
        Bootstrap.status(app, "pairing");
        Thread worker = new Thread(() -> {
            try {
                LocalAdb.pair(app, port, code);
                if (!completed.compareAndSet(false, true)) return;
                Bootstrap.settings(app).edit().putBoolean(Bootstrap.PAIRED, true)
                    .putString(Bootstrap.STATUS, "paired").apply();
                if (enable) Bootstrap.optIn(app, true);
                finished.run();
            } catch (Exception failed) {
                if (completed.compareAndSet(false, true)) {
                    Log.w("WatchtowerBootstrap", "Local ADB pairing failed: " + failed.getClass().getSimpleName());
                    Bootstrap.status(app, "pair-failed");
                    finished.run();
                }
            } finally {
                PAIRING.set(false);
            }
        }, "Watchtower local ADB pairing");
        worker.start();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (completed.compareAndSet(false, true)) {
                worker.interrupt();
                Log.w("WatchtowerBootstrap", "Local ADB pairing timed out");
                Bootstrap.status(app, "pair-failed");
                finished.run();
            }
        }, 9_000);
    }

}
