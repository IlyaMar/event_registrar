package com.eventregister;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;

import org.json.JSONException;

import java.io.IOException;

public final class TypePickerActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EventStore.IO.execute(() -> {
            try {
                EventStore.State state = new EventStore(this).read();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showPicker(state);
                    }
                });
            } catch (IOException | JSONException error) {
                EventWidget.reportError(getApplicationContext(), error);
                runOnUiThread(this::finish);
            }
        });
    }

    private void showPicker(EventStore.State state) {
        String[] choices = state.types().toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("Choose event type")
                .setSingleChoiceItems(choices, state.types().indexOf(state.type()), (dialog, index) -> {
                    dialog.dismiss();
                    EventStore.IO.execute(() -> select(choices[index]));
                })
                .setNeutralButton("Manage types", (dialog, which) -> {
                    startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.SHOW_TYPES, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    finish();
                })
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> finish())
                .setOnCancelListener(dialog -> finish())
                .show();
    }

    private void select(String choice) {
        try {
            EventStore store = new EventStore(this);
            store.selectType(choice);
            EventWidget.publishAll(this, store.read());
        } catch (IOException | JSONException error) {
            EventWidget.reportError(getApplicationContext(), error);
        }
        runOnUiThread(this::finish);
    }
}
