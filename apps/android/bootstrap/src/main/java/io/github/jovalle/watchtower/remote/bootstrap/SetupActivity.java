package io.github.jovalle.watchtower.remote.bootstrap;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class SetupActivity extends Activity {
    private TextView status;
    private EditText port;
    private EditText code;
    private Button pair;
    private Button toggle;
    private Button start;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
        (settings, name) -> runOnUiThread(this::refresh);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(28 * getResources().getDisplayMetrics().density);
        column.setPadding(pad * 2, pad, pad * 2, pad);
        scroll.addView(column);
        setContentView(scroll);
        TextView title = text(column, R.string.app_name);
        title.setTextSize(28);
        if (!Bootstrap.supported(this)) {
            text(column, R.string.unsupported);
            return;
        }
        text(column, R.string.instructions);
        status = text(column, R.string.disabled);
        button(column, R.string.open_settings, () -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            } catch (ActivityNotFoundException unavailable) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });
        port = number(column, R.string.port, false);
        code = number(column, R.string.code, true);
        pair = button(column, R.string.pair, this::pair);
        toggle = button(column, R.string.enable, () -> {
            Bootstrap.optIn(this, !Bootstrap.enabled(this));
            refresh();
        });
        start = button(column, R.string.start, () -> {
            Bootstrap.status(this, "waiting");
            StartJob.schedule(this, 0);
        });
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        Bootstrap.settings(this).registerOnSharedPreferenceChangeListener(listener);
        refresh();
    }

    @Override protected void onPause() {
        Bootstrap.settings(this).unregisterOnSharedPreferenceChangeListener(listener);
        super.onPause();
    }

    private void pair() {
        int pairingPort;
        try {
            pairingPort = Integer.parseInt(port.getText().toString());
        } catch (NumberFormatException invalid) {
            pairingPort = 0;
        }
        String pairingCode = code.getText().toString();
        code.setText("");
        if (!BootstrapPolicy.validPairing(pairingPort, pairingCode)) {
            Bootstrap.status(this, "invalid-pairing");
            return;
        }
        PairReceiver.begin(this, pairingPort, pairingCode, false, () -> runOnUiThread(this::refresh));
    }

    private void refresh() {
        if (status == null) return;
        SharedPreferences settings = Bootstrap.settings(this);
        boolean paired = settings.getBoolean(Bootstrap.PAIRED, false);
        boolean enabled = Bootstrap.enabled(this);
        String statusValue = settings.getString(Bootstrap.STATUS, "disabled");
        int state = switch (statusValue) {
            case "pairing" -> R.string.pairing;
            case "paired" -> Bootstrap.hasPermission(this) ? R.string.paired : R.string.needs_permission;
            case "pair-failed" -> R.string.pair_failed;
            case "invalid-pairing" -> R.string.invalid_pairing;
            case "waiting" -> R.string.waiting;
            case "started" -> R.string.started;
            case "start-failed" -> R.string.start_failed;
            default -> paired ? R.string.disabled : R.string.needs_pairing;
        };
        status.setText(state);
        pair.setEnabled(!"pairing".equals(statusValue));
        toggle.setText(enabled ? R.string.disable : R.string.enable);
        toggle.setEnabled(paired && Bootstrap.hasPermission(this));
        start.setEnabled(enabled);
    }

    private TextView text(LinearLayout column, int label) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(18);
        column.addView(view);
        return view;
    }

    private EditText number(LinearLayout column, int hint, boolean secret) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER
            | (secret ? InputType.TYPE_NUMBER_VARIATION_PASSWORD : InputType.TYPE_NUMBER_VARIATION_NORMAL));
        if (secret) {
            input.setSaveEnabled(false);
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        column.addView(input);
        return input;
    }

    private Button button(LinearLayout column, int label, Runnable run) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(view -> run.run());
        column.addView(button);
        return button;
    }
}
