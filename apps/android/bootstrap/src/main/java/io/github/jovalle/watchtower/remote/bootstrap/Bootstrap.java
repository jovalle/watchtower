package io.github.jovalle.watchtower.remote.bootstrap;

import android.Manifest;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.UserManager;

final class Bootstrap {
    static final String ENABLED = "enabled";
    static final String PAIRED = "paired";
    static final String STATUS = "status";

    private Bootstrap() {}

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("bootstrap", Context.MODE_PRIVATE);
    }

    static boolean supported(Context context) {
        return "sony".equalsIgnoreCase(Build.MANUFACTURER)
            && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            && context.getSystemService(UserManager.class).isSystemUser();
    }

    static boolean hasPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
            == PackageManager.PERMISSION_GRANTED;
    }

    static boolean enabled(Context context) {
        SharedPreferences settings = settings(context);
        return supported(context) && hasPermission(context)
            && settings.getBoolean(ENABLED, false) && settings.getBoolean(PAIRED, false);
    }

    static void optIn(Context context, boolean enabled) {
        if (enabled && (!supported(context) || !hasPermission(context))) return;
        settings(context).edit().putBoolean(ENABLED, enabled)
            .putString(STATUS, enabled ? "waiting" : "disabled").apply();
        if (enabled) {
            StartJob.schedule(context, 0);
        } else {
            context.getSystemService(JobScheduler.class).cancel(StartJob.ID);
        }
    }

    static void status(Context context, String value) {
        settings(context).edit().putString(STATUS, value).apply();
    }
}
