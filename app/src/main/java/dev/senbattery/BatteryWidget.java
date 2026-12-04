package dev.senbattery;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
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

        views.setTextViewText(R.id.widget_time, formatFooter(context, prefs, selected));

        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        views.setOnClickPendingIntent(R.id.widget_root, tap);
        return views;
    }

    private static String formatFooter(Context context, SharedPreferences prefs, boolean selected) {
        if (!selected) return context.getString(R.string.widget_choose);
        long savedTime = prefs.getLong("time", 0);
        boolean stale = prefs.getBoolean("stale", false);
        String rawStatus = prefs.getString("status", "");
        if (savedTime > 0) {
            Date readAt = new Date(savedTime);
            String timestamp = DateUtils.isToday(savedTime)
                    ? DateFormat.getTimeFormat(context).format(readAt)
                    : DateFormat.getDateFormat(context).format(readAt)
                            + " " + DateFormat.getTimeFormat(context).format(readAt);
            if (stale && !rawStatus.isEmpty()) {
                return timestamp + " · " + compactStatus(rawStatus);
            }
            return context.getString(R.string.widget_last_read, timestamp);
        }
        return rawStatus.isEmpty() ? context.getString(R.string.widget_unread) : compactStatus(rawStatus);
    }

    private static String compactStatus(String status) {
        if (status.contains("Bluetooth đang tắt")) return "Bluetooth tắt";
        if (status.contains("ngắt kết nối")) return "Chưa kết nối";
        if (status.contains("hủy ghép đôi")) return "Hủy ghép đôi";
        if (status.contains("ghép đôi")) return "Chưa ghép đôi";
        if (status.contains("chưa phản hồi")) return "Chưa phản hồi";
        if (status.contains("Không kết nối được")) return "Chưa kết nối";
        return status.endsWith(".") ? status.substring(0, status.length() - 1) : status;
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
