package io.github.jovalle.watchtower.remote.bootstrap;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.PersistableBundle;
import android.util.Log;

public final class StartJob extends JobService {
    static final int ID = 1;
    private static final String ATTEMPT = "attempt";

    private JobParameters active;
    private Thread worker;

    static void schedule(Context context, int attempt) {
        long delay = BootstrapPolicy.retryDelay(attempt);
        if (delay < 0 || !Bootstrap.enabled(context)) return;
        PersistableBundle extras = new PersistableBundle();
        extras.putInt(ATTEMPT, attempt);
        JobInfo job = new JobInfo.Builder(ID, new ComponentName(context, StartJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency(delay)
            .setExtras(extras)
            .build();
        context.getSystemService(JobScheduler.class).schedule(job);
    }

    @Override public boolean onStartJob(JobParameters parameters) {
        if (!Bootstrap.enabled(this)) return false;
        if (worker != null) worker.interrupt();
        active = parameters;
        Handler handler = new Handler(getMainLooper());
        worker = new Thread(() -> {
            boolean started = false;
            try {
                LocalAdb.startCapture(this);
                started = true;
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (Exception unavailable) {
                // A trusted connection may take time to become available after the TV starts.
                Log.w("WatchtowerBootstrap", "Startup attempt failed: " + unavailable.getClass().getSimpleName());
            }
            boolean result = started;
            handler.post(() -> complete(parameters, result));
        }, "Watchtower local ADB");
        worker.start();
        Thread current = worker;
        handler.postDelayed(() -> {
            if (worker == current) current.interrupt();
        }, 20_000);
        return true;
    }

    @Override public boolean onStopJob(JobParameters parameters) {
        if (active == parameters) {
            worker.interrupt();
            active = null;
            worker = null;
            new Handler(getMainLooper()).post(() -> schedule(this,
                parameters.getExtras().getInt(ATTEMPT) + 1));
        }
        return false;
    }

    private void complete(JobParameters parameters, boolean started) {
        if (active != parameters) return;
        active = null;
        worker = null;
        jobFinished(parameters, false);
        if (!Bootstrap.enabled(this)) return;
        int next = parameters.getExtras().getInt(ATTEMPT) + 1;
        if (started) {
            Bootstrap.status(this, "started");
        } else if (BootstrapPolicy.retryDelay(next) >= 0) {
            Bootstrap.status(this, "waiting");
            schedule(this, next);
        } else {
            Bootstrap.status(this, "start-failed");
        }
    }

    public static final class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) && Bootstrap.enabled(context)) {
                Bootstrap.status(context, "waiting");
                schedule(context, 0);
            }
        }
    }
}
