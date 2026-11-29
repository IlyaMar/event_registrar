package com.eventregister;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;

import java.io.IOException;
import java.io.OutputStream;

public final class MainActivity extends Activity {
    static final String SHOW_TYPES = "showTypes";
    private static final int EXPORT = 1;

    private ScrollView scroll;
    private LinearLayout root;
    private LinearLayout types;
    private TextView settingsHeading;
    private TextView timerType;
    private TextView timerStatus;
    private TextView idleTime;
    private Chronometer timer;
    private Button advance;
    private Button clear;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildScreen();
        showRequestedSection(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showRequestedSection(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        update(store -> {}, false);
    }

    @Override
    protected void onPause() {
        timer.stop();
        super.onPause();
    }

    private void buildScreen() {
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, top, right, bottom);
            return insets;
        });

        FrameLayout frame = new FrameLayout(this);
        root = column();
        root.setPadding(dp(24), dp(26), dp(24), dp(32));
        FrameLayout.LayoutParams page = new FrameLayout.LayoutParams(
                Math.min(getResources().getDisplayMetrics().widthPixels, dp(560)), -2,
                android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
        frame.addView(root, page);
        scroll.addView(frame);
        setContentView(scroll);

        TextView title = label(getString(R.string.app_name), 32, R.color.text_primary, true);
        markHeading(title);
        add(root, title, 0);
        add(root, label("Time and log events from your home screen.", 15, R.color.text_secondary, false), 4);
        buildTimer();
        buildWidgetSetup();
        buildTypes();
        buildFiles();
    }

    private void buildTimer() {
        LinearLayout panel = card();
        add(root, panel, 24);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        timerType = label(getString(R.string.default_type), 16, R.color.text_primary, true);
        row.addView(timerType, new LinearLayout.LayoutParams(0, -2, 1));
        timerStatus = label(getString(R.string.ready), 13, R.color.text_secondary, true);
        row.addView(timerStatus);
        panel.addView(row);

        FrameLayout time = new FrameLayout(this);
        idleTime = label(getString(R.string.idle_time), 48, R.color.text_primary, false);
        idleTime.setTypeface(Typeface.MONOSPACE);
        timer = new Chronometer(this);
        timer.setTextSize(48);
        timer.setTypeface(Typeface.MONOSPACE);
        timer.setTextColor(getColor(R.color.text_primary));
        timer.setVisibility(View.GONE);
        time.addView(idleTime);
        time.addView(timer);
        add(panel, time, 4);

        advance = button(getString(R.string.start), true, view -> {
            EventStore.Clock now = EventStore.Clock.now(this);
            update(store -> store.advance(now), true);
        });
        advance.setEnabled(false);
        add(panel, advance, 12);

        LinearLayout actions = new LinearLayout(this);
        clear = button(getString(R.string.clear), false, view -> update(EventStore::clear, true));
        clear.setEnabled(false);
        actions.addView(clear, new LinearLayout.LayoutParams(0, -2, 1));
        Button choose = button(getString(R.string.choose_type), false,
                view -> startActivity(new Intent(this, TypePickerActivity.class)));
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
        half.setMarginStart(dp(8));
        actions.addView(choose, half);
        add(panel, actions, 8);
    }

    private void buildTypes() {
        settingsHeading = heading("Event types");
        add(root, settingsHeading, 26);
        LinearLayout panel = card();
        types = column();
        panel.addView(types);
        add(panel, button("Add type", false, view -> showAddType()), 10);
        add(root, panel, 10);
    }

    private void buildFiles() {
        add(root, heading("Event log"), 26);
        LinearLayout panel = card();
        panel.addView(label(EventStore.CSV_FILENAME, 16, R.color.text_primary, true));
        add(panel, label("Completed events record the type, start time and duration in milliseconds.",
                14, R.color.text_secondary, false), 4);
        add(panel, label(getString(R.string.csv_folder), 13, R.color.text_secondary, true), 12);
        TextView folder = label(getFilesDir().getAbsolutePath(), 13, R.color.text_primary, false);
        folder.setTypeface(Typeface.MONOSPACE);
        folder.setTextIsSelectable(true);
        add(panel, folder, 2);
        add(panel, button("Export CSV", false, view -> {
            Intent document = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/csv")
                    .putExtra(Intent.EXTRA_TITLE, EventStore.CSV_FILENAME);
            startActivityForResult(document, EXPORT);
        }), 12);
        add(root, panel, 10);
    }

    private void buildWidgetSetup() {
        add(root, heading("Home-screen widget"), 26);
        LinearLayout panel = card();
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        if (manager.isRequestPinAppWidgetSupported()) {
            add(panel, button("Add widget", false, view ->
                    manager.requestPinAppWidget(new ComponentName(this, EventWidget.class), null, null)), 0);
        } else {
            panel.addView(label("Touch and hold an empty spot on your home screen, open Widgets, "
                    + "and add Event Register.", 14, R.color.text_secondary, false));
        }
        add(root, panel, 10);
    }

    private void showAddType() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Type name");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        FrameLayout content = new FrameLayout(this);
        content.setPadding(dp(22), dp(8), dp(22), 0);
        content.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Add event type")
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Add", null)
                .create();
        input.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setOnClickListener(view -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError("Enter a type name.");
                return;
            }
            save.setEnabled(false);
            update(store -> {
                boolean added = store.addType(name);
                runOnUiThread(() -> {
                    if (!dialog.isShowing()) {
                        return;
                    }
                    if (added) {
                        dialog.dismiss();
                    } else {
                        save.setEnabled(true);
                        input.setError("That type already exists.");
                    }
                });
            }, true, () -> save.setEnabled(true));
        });
    }

    private void showRequestedSection(Intent intent) {
        if (intent.getBooleanExtra(SHOW_TYPES, false)) {
            scroll.post(() -> scroll.smoothScrollTo(0, settingsHeading.getTop()));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == EXPORT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri destination = data.getData();
            update(store -> {
                try (OutputStream output = getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) {
                        throw new IOException("Could not open the export destination");
                    }
                    store.exportTo(output);
                }
                runOnUiThread(() -> Toast.makeText(this, "CSV exported", Toast.LENGTH_SHORT).show());
            }, false);
        }
    }

    private interface StoreAction {
        void run(EventStore store) throws IOException, JSONException;
    }

    private void update(StoreAction action, boolean refreshWidget) {
        update(action, refreshWidget, () -> {});
    }

    private void update(StoreAction action, boolean refreshWidget, Runnable onError) {
        EventStore.IO.execute(() -> {
            try {
                EventStore store = new EventStore(this);
                action.run(store);
                EventStore.State state = store.read();
                if (refreshWidget) {
                    EventWidget.publishAll(this, state);
                }
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        render(state);
                    }
                });
            } catch (IOException | JSONException error) {
                EventWidget.reportError(getApplicationContext(), error);
                runOnUiThread(onError);
            }
        });
    }

    private void render(EventStore.State state) {
        EventStore.Event event = state.event();
        boolean running = event != null;
        timerType.setText(state.type());
        timerStatus.setText(running ? R.string.tracking : R.string.ready);
        timerStatus.setTextColor(getColor(running ? R.color.accent : R.color.text_secondary));
        idleTime.setVisibility(running ? View.GONE : View.VISIBLE);
        timer.setVisibility(running ? View.VISIBLE : View.GONE);
        if (running) {
            EventStore.Clock now = EventStore.Clock.now(this);
            timer.setBase(now.elapsed() - event.duration(now));
            timer.start();
        } else {
            timer.stop();
        }
        advance.setText(running ? R.string.save_next : R.string.start);
        advance.setEnabled(true);
        clear.setEnabled(running);
        clear.setAlpha(running ? 1f : 0.55f);

        types.removeAllViews();
        for (String name : state.types()) {
            TextView type = label(name, 15, R.color.text_primary, false);
            type.setPadding(dp(2), dp(7), dp(2), dp(7));
            types.addView(type);
        }
    }

    private LinearLayout card() {
        LinearLayout card = column();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(shape(R.color.surface, 20));
        return card;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView heading(String text) {
        TextView heading = label(text, 19, R.color.text_primary, true);
        markHeading(heading);
        return heading;
    }

    private static void markHeading(TextView label) {
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            label.setAccessibilityHeading(true);
        }
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(getColor(color));
        if (bold) {
            label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return label;
    }

    private Button button(String text, boolean primary, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(15);
        button.setAllCaps(false);
        button.setTextColor(getColor(primary ? R.color.on_accent : R.color.text_primary));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(10), dp(7), dp(10), dp(7));
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x33211545 : 0x33ffffff),
                shape(primary ? R.color.accent : R.color.control, 12), null));
        button.setOnClickListener(click);
        return button;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(getColor(color));
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private void add(LinearLayout parent, View child, int marginTop) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(marginTop);
        parent.addView(child, params);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
