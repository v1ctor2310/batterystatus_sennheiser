package dev.senbattery;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/** Applies a single device reading to the alert notification, preferences and widget. */
final class BatteryReadings {
    static final int ALERT_ID = 2;
    private static final String ALERTS = "battery_alerts";

    private BatteryReadings() {}

    static void createAlertChannel(NotificationManager manager) {
        if (manager == null) return;
        manager.createNotificationChannel(new NotificationChannel(ALERTS, "Cảnh báo cần sạc",
                NotificationManager.IMPORTANCE_HIGH));
    }

    static Notification.Builder notification(Context context, String channel) {
        PendingIntent open = PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(open).setShowWhen(false);
    }

    static void record(Context context, int left, int right, int box, String status) {
        SharedPreferences p = Store.prefs(context);
        int alerted = applyAlertPolicy(context, p, left, right, box);
        SharedPreferences.Editor edit = p.edit().putInt("left", left).putInt("right", right)
                .putInt("case", box).putString("status", status).putBoolean("stale", false)
                .putInt("alerted", alerted);
        if (left >= 0 || right >= 0 || box >= 0) {
            edit.putLong("time", System.currentTimeMillis());
        }
        edit.apply();
        BatteryWidget.updateAll(context);
    }

    /** Preserves the last valid battery levels when the headset is sleeping, disconnected, or BT is off. */
    static void recordFailure(Context context, String status) {
        Store.prefs(context).edit().putString("status", status).putBoolean("stale", true).apply();
        BatteryWidget.updateAll(context);
    }

    /** Re-evaluates low-battery alerts against cached readings after the threshold changes. */
    static void reevaluate(Context context) {
        SharedPreferences p = Store.prefs(context);
        if (p.getString("address", "").isEmpty()) return;
        int left = p.getInt("left", -1);
        int right = p.getInt("right", -1);
        int box = p.getInt("case", -1);
        if (left < 0 && right < 0 && box < 0 && p.getInt("alerted", 0) == 0) return;
        int alerted = applyAlertPolicy(context, p, left, right, box);
        p.edit().putInt("alerted", alerted).apply();
    }

    private static int applyAlertPolicy(Context context, SharedPreferences p, int left, int right, int box) {
        int threshold = p.getInt("threshold", BatteryPolicy.DEFAULT_THRESHOLD);
        int old = p.getInt("alerted", 0);
        BatteryPolicy.Decision decision = BatteryPolicy.evaluate(threshold, old, left, right, box);
        int alerted = decision.recoveredMask;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return alerted;
        createAlertChannel(manager);
        if (decision.newLowMask != 0 && postAlert(context, manager, decision.lowMask, left, right, box, threshold, false)) {
            alerted |= decision.newLowMask;
        } else if (decision.recoveredMask != old && decision.newLowMask == 0) {
            if (decision.lowMask == 0) {
                manager.cancel(ALERT_ID);
            } else {
                for (StatusBarNotification n : manager.getActiveNotifications()) {
                    if (n.getId() == ALERT_ID) {
                        postAlert(context, manager, decision.lowMask, left, right, box, threshold, true);
                    }
                }
            }
        }
        return alerted;
    }

    private static boolean postAlert(Context context, NotificationManager manager, int mask, int left, int right, int box,
                                     int threshold, boolean silent) {
        NotificationChannel channel = manager.getNotificationChannel(ALERTS);
        if (!manager.areNotificationsEnabled() || channel == null
                || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return false;
        }
        List<String> parts = new ArrayList<>();
        if ((mask & BatteryPolicy.LEFT) != 0) parts.add("tai trái " + left + "%");
        if ((mask & BatteryPolicy.RIGHT) != 0) parts.add("tai phải " + right + "%");
        if ((mask & BatteryPolicy.CASE) != 0) parts.add("hộp " + box + "%");
        if (parts.isEmpty()) return false;
        String message = formatSummary(parts);
        try {
            manager.notify(ALERT_ID, notification(context, ALERTS)
                    .setContentTitle("Cần sạc · Pin dưới " + threshold + "%")
                    .setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message))
                    .setOnlyAlertOnce(silent).setAutoCancel(true).build());
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    private static String formatSummary(List<String> parts) {
        String joined = String.join(" · ", parts);
        return Character.toUpperCase(joined.charAt(0)) + joined.substring(1);
    }
}
