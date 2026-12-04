package dev.senbattery;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.RemoteViews;

/** Home-screen Samsung-style circular battery view for left bud, right bud, and case. */
public final class BatteryWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        if (widgetIds.length > 0) {
            manager.updateAppWidget(widgetIds, views(context));
        }
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int widgetId, Bundle newOptions) {
        manager.updateAppWidget(widgetId, views(context));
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
        boolean active = !prefs.getString("address", "").isEmpty() && !prefs.getBoolean("stale", false);
        int threshold = prefs.getInt("threshold", BatteryPolicy.DEFAULT_THRESHOLD);
        int left = active ? prefs.getInt("left", -1) : -1;
        int right = active ? prefs.getInt("right", -1) : -1;
        int box = active ? prefs.getInt("case", -1) : -1;

        int track = context.getColor(R.color.widget_ring_track);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.battery_widget);

        setSlot(context, views, R.id.widget_left_ring, R.id.widget_left_level, R.string.widget_left,
                left, threshold, track);
        setSlot(context, views, R.id.widget_right_ring, R.id.widget_right_level, R.string.widget_right,
                right, threshold, track);
        setSlot(context, views, R.id.widget_case_ring, R.id.widget_case_level, R.string.widget_case,
                box, threshold, track);

        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        views.setOnClickPendingIntent(R.id.widget_root, tap);
        return views;
    }

    private static void setSlot(Context context, RemoteViews views, int ringId, int textId,
                                int labelId, int value, int threshold, int track) {
        boolean known = value >= 0 && value <= 100;
        int ringColor = ringColor(context, value, threshold);
        views.setImageViewBitmap(ringId,
                BatteryRingBitmap.create(context, known ? value : -1, 52, ringColor, track, 0.105f, 0.105f));
        String text = known ? value + "%" : context.getString(R.string.widget_unknown);
        views.setTextViewText(textId, text);
        String spoken = known ? text : context.getString(R.string.widget_unread);
        views.setContentDescription(textId,
                context.getString(R.string.widget_battery_a11y, context.getString(labelId), spoken));
    }

    private static int ringColor(Context context, int value, int threshold) {
        if (value < 0) return context.getColor(R.color.widget_fg);
        if (value <= 15) return context.getColor(R.color.widget_ring_critical);
        if (value < threshold) return context.getColor(R.color.widget_ring_low);
        if (value < 60) return context.getColor(R.color.widget_ring_mid);
        return context.getColor(R.color.widget_ring_high);
    }
}
