package dev.senbattery;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;

public final class Store {
    private Store() {}

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("battery", Context.MODE_PRIVATE);
    }

    public static void select(Context context, String address, String name) {
        SharedPreferences p = prefs(context);
        if (address.equals(p.getString("address", ""))) return;
        int threshold = p.getInt("threshold", BatteryPolicy.DEFAULT_THRESHOLD);
        p.edit().clear().putString("address", address).putString("name", name)
            .putInt("threshold", threshold).apply();
        context.getSystemService(NotificationManager.class).cancel(BatteryReadings.ALERT_ID);
        BatteryWidget.updateAll(context);
    }

    public static void setThreshold(Context context, int level) {
        if (level >= 1 && level <= 100) prefs(context).edit().putInt("threshold", level).apply();
    }
}
