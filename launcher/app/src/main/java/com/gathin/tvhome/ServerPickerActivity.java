package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

/**
 * TV-friendly screen behind the "Best server" Home tile: which countries to try and for what.
 * The choice is saved in the observer's preferences and read by {@link ServerPicker}; closing
 * this screen returns to Home before Incy is opened, so the picker starts from a clean state.
 */
public class ServerPickerActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server_picker);

        final CheckBox finland = findViewById(R.id.pickFinland);
        final CheckBox sweden = findViewById(R.id.pickSweden);
        final RadioGroup profiles = findViewById(R.id.pickProfiles);
        final TextView hint = findViewById(R.id.pickHint);

        SharedPreferences prefs = getSharedPreferences(VpnServerObserver.PREFS, MODE_PRIVATE);
        finland.setChecked(prefs.getBoolean(ServerPicker.KEY_FINLAND, true));
        sweden.setChecked(prefs.getBoolean(ServerPicker.KEY_SWEDEN, true));
        String profile = prefs.getString(ServerPicker.KEY_PROFILE, ServerPicker.PROFILE_GAME);
        if (ServerPicker.PROFILE_CONSOLE.equals(profile)) {
            profiles.check(R.id.pickConsole);
        } else if (ServerPicker.PROFILE_STREAM.equals(profile)) {
            profiles.check(R.id.pickStream);
        } else {
            profiles.check(R.id.pickGame);
        }

        profiles.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == R.id.pickConsole) hint.setText(R.string.pick_hint_console);
            else if (checkedId == R.id.pickStream) hint.setText(R.string.pick_hint_stream);
            else hint.setText(R.string.pick_hint_game);
        });

        Button start = findViewById(R.id.pickStart);
        start.setOnClickListener(v -> {
            if (!finland.isChecked() && !sweden.isChecked()) {
                hint.setText(R.string.pick_hint_none);
                return;
            }
            String chosen;
            int id = profiles.getCheckedRadioButtonId();
            if (id == R.id.pickConsole) chosen = ServerPicker.PROFILE_CONSOLE;
            else if (id == R.id.pickStream) chosen = ServerPicker.PROFILE_STREAM;
            else chosen = ServerPicker.PROFILE_GAME;
            prefs.edit()
                    .putBoolean(ServerPicker.KEY_FINLAND, finland.isChecked())
                    .putBoolean(ServerPicker.KEY_SWEDEN, sweden.isChecked())
                    .putString(ServerPicker.KEY_PROFILE, chosen)
                    .apply();
            finish();
            ServerPicker.start(getApplicationContext());
        });

        Button cancel = findViewById(R.id.pickCancel);
        cancel.setOnClickListener(v -> finish());

        finland.requestFocus();
    }
}
