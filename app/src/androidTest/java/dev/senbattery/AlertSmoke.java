package dev.senbattery;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

/** Synthetic device readings through the same persistence and notification path as live Bluetooth. */
public final class AlertSmoke {
    private AlertSmoke() {}

    public static void checkDenied(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        expect(!manager.areNotificationsEnabled(), "Notification permission should be denied");
        BatteryReadings.createAlertChannel(manager);
        BatteryReadings.record(context, 29, 30, -1, "fixture");
        expect(Store.prefs(context).getInt("left", -1) == 29, "Reading saved despite denial");
        expect(Store.prefs(context).getInt("alerted", -1) == 0, "Denied warning eligible for retry");
        expect(findAlert(manager) == null, "Unexpected notification with permission denied");
    }

    public static void checkGranted(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        expect(manager.areNotificationsEnabled(), "Notifications should be enabled");
        BatteryReadings.createAlertChannel(manager);
        Store.setThreshold(context, 30);
        BatteryReadings.record(context, 30, 30, -1, "fixture");
        expect(Store.prefs(context).getInt("alerted", -1) == 0, "No latch at exactly 30%");
        expect(findAlert(manager) == null, "Unexpected warning at threshold");

        BatteryReadings.record(context, 29, 30, 10, "fixture");
        awaitAlert(manager, "Tai trái 29% · hộp 10%", 30);
        expect(manager.getActiveNotifications().length == 1, "Expected one grouped notification");
        expect(Store.prefs(context).getInt("alerted", -1) == (BatteryPolicy.LEFT | BatteryPolicy.CASE),
                "Only the two low components should be latched");
        manager.cancel(BatteryReadings.ALERT_ID);
        awaitAlert(manager, null, 30);
        BatteryReadings.record(context, 29, 30, 10, "fixture");
        // NotificationManager enqueues asynchronously. Give a duplicate post time to appear.
        SystemClock.sleep(500);
        expect(findAlert(manager) == null, "Repeated low reading reposted dismissed notification");

        BatteryReadings.record(context, 80, 80, 40, "fixture");
        Store.setThreshold(context, 45);
        BatteryReadings.record(context, 80, 80, 40, "fixture");
        awaitAlert(manager, "hộp 40%", 45);
        BatteryReadings.record(context, 80, 80, 45, "fixture");
        awaitAlert(manager, null, 45);
    }

    private static void awaitAlert(NotificationManager manager, String text, int threshold) {
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        do {
            Notification n = findAlert(manager);
            if (text == null && n == null) return;
            if (text != null && n != null && text.contentEquals(n.extras.getCharSequence(Notification.EXTRA_TEXT, ""))
                    && ("Cần sạc · Pin dưới " + threshold + "%").contentEquals(
                            n.extras.getCharSequence(Notification.EXTRA_TITLE, ""))) return;
            SystemClock.sleep(50);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Notification state did not reach expected value: " + text);
    }

    private static Notification findAlert(NotificationManager manager) {
        for (StatusBarNotification sbn : manager.getActiveNotifications()) {
            if (sbn.getId() == BatteryReadings.ALERT_ID) return sbn.getNotification();
        }
        return null;
    }

    private static void expect(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
