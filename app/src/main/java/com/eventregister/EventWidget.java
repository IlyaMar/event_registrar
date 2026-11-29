package com.eventregister;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;

import org.json.JSONException;

import java.io.IOException;

public final class EventWidget extends AppWidgetProvider {
    private static final String ADVANCE = "com.eventregister.widget.ADVANCE";
    private static final String CLEAR = "com.eventregister.widget.CLEAR";
    private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!ADVANCE.equals(action) && !CLEAR.equals(action)
                && !Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            super.onReceive(context, intent);
            return;
        }

        EventStore.Clock pressedAt = EventStore.Clock.now(context);
        PendingResult result = goAsync();
        EventStore.IO.execute(() -> {
            try {
                EventStore store = new EventStore(context);
                if (ADVANCE.equals(action)) {
                    store.advance(pressedAt);
                } else if (CLEAR.equals(action)) {
                    store.clear();
                }
                publishAll(context, store.read());
            } catch (IOException | JSONException error) {
                reportError(context, error);
            } finally {
                result.finish();
            }
        });
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        PendingResult result = goAsync();
        EventStore.IO.execute(() -> {
            try {
                publish(context, widgetIds, new EventStore(context).read());
            } catch (IOException | JSONException error) {
                reportError(context, error);
                publish(context, widgetIds, null);
            } finally {
                result.finish();
            }
        });
    }

    static void publishAll(Context context, EventStore.State state) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        publish(context, manager.getAppWidgetIds(new ComponentName(context, EventWidget.class)), state);
    }

    private static void publish(Context context, int[] ids, EventStore.State state) {
        if (ids.length == 0) {
            return;
        }
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.event_widget);
        EventStore.Clock now = EventStore.Clock.now(context);
        EventStore.Event event = state == null ? null : state.event();
        boolean running = event != null;

        views.setTextViewText(R.id.widget_type_name,
                state == null ? context.getString(R.string.app_name) : state.type());
        views.setViewVisibility(R.id.widget_status, running ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_timer, running ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_idle, running ? View.GONE : View.VISIBLE);
        views.setChronometer(R.id.widget_timer, running ? now.elapsed() - event.duration(now) : now.elapsed(),
                null, running);
        views.setContentDescription(R.id.widget_a,
                context.getString(running ? R.string.widget_save : R.string.widget_start));
        views.setOnClickPendingIntent(R.id.widget_a, buttonIntent(context, ADVANCE));
        views.setOnClickPendingIntent(R.id.widget_b, buttonIntent(context, CLEAR));
        views.setOnClickPendingIntent(R.id.widget_c,
                activityIntent(context, TypePickerActivity.class));
        views.setOnClickPendingIntent(R.id.widget_header,
                activityIntent(context, MainActivity.class));
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views);
    }

    private static PendingIntent buttonIntent(Context context, String action) {
        Intent intent = new Intent(context, EventWidget.class).setAction(action);
        return PendingIntent.getBroadcast(context, 0, intent, FLAGS);
    }

    private static PendingIntent activityIntent(Context context, Class<?> activity) {
        Intent intent = new Intent(context, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, 0, intent, FLAGS);
    }

    static void reportError(Context context, Exception error) {
        Log.e("EventRegister", "Event log operation failed", error);
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(context, R.string.storage_error, Toast.LENGTH_SHORT).show());
    }
}
