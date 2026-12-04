package dev.senbattery;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.format.DateFormat;
import android.widget.RemoteViews;

import java.util.Date;

/** Home-screen view of the latest sample saved by the Bluetooth monitor. */
public final class BatteryWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        if (widgetIds.length > 0) {
            manager.updateAppWidget(widgetIds, views(context));
        }
    }

    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, BatteryWidget.class));
        if (ids.length > 0) {
            manager.updateAppWidget(ids, views(context));
        }
    }

    private static RemoteViews views(Context context) {
        SharedPreferences prefs = Store.prefs(context);
        boolean selected = !prefs.getString("address", "").isEmpty();
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.battery_widget);
        setLevel(context, views, R.id.widget_left_level, R.string.widget_left,
                selected ? prefs.getInt("left", -1) : -1);
        setLevel(context, views, R.id.widget_right_level, R.string.widget_right,
                selected ? prefs.getInt("right", -1) : -1);
        setLevel(context, views, R.id.widget_case_level, R.string.widget_case,
                selected ? prefs.getInt("case", -1) : -1);

        String status = context.getString(selected ? R.string.widget_unread : R.string.widget_choose);
        long savedTime = prefs.getLong("time", 0);
        if (selected && savedTime > 0) {
            Date readAt = new Date(savedTime);
            String timestamp = DateFormat.getDateFormat(context).format(readAt)
                    + " " + DateFormat.getTimeFormat(context).format(readAt);
            status = context.getString(R.string.widget_last_read, timestamp);
        }
        views.setTextViewText(R.id.widget_time, status);

        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, tap);
        return views;
    }

    private static void setLevel(Context context, RemoteViews views, int viewId, int labelId, int value) {
        boolean known = value >= 0 && value <= 100;
        String text = known ? value + "%" : context.getString(R.string.widget_unknown);
        views.setTextViewText(viewId, text);
        String spoken = known ? text : context.getString(R.string.widget_unread);
        views.setContentDescription(viewId,
                context.getString(R.string.widget_battery_a11y, context.getString(labelId), spoken));
    }
}
