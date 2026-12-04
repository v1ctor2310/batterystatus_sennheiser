package dev.senbattery;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.List;

public final class MonitorService extends Service {
    static final int ALERT_ID = 2;
    private static final int MONITOR_ID = 1;
    private static final String ALERTS = "battery_alerts";
    private static final String MONITOR = "battery_monitor";
    private static final long INTERVAL = 5 * 60_000L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::read;
    private BluetoothReader active;
    private boolean destroyed;
    private static boolean running;

    // Both the service and activity access this on the main thread.
    public static boolean isRunning() { return running; }

    public static void start(Context context, boolean continuous) {
        try {
            context.startForegroundService(new Intent(context, MonitorService.class)
                .putExtra("continuous", continuous));
        } catch (IllegalStateException | SecurityException e) {
            unavailable(context, "Mở ứng dụng và cấp quyền để đọc pin.");
        }
    }

    public static void stop(Context context) {
        Store.prefs(context).edit().putBoolean("monitoring", false).apply();
        context.stopService(new Intent(context, MonitorService.class));
        BatteryWidget.updateAll(context);
    }

    private static void unavailable(Context context, String message) {
        Store.prefs(context).edit().putString("status", message).putBoolean("monitoring", false)
            .putInt("left", -1).putInt("right", -1).putInt("case", -1).apply();
        BatteryWidget.updateAll(context);
    }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(MONITOR, "Theo dõi tai nghe",
                NotificationManager.IMPORTANCE_LOW));
        manager.createNotificationChannel(new NotificationChannel(ALERTS, "Cảnh báo cần sạc",
                NotificationManager.IMPORTANCE_HIGH));
    }

    private Notification.Builder notification(String channel) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(open).setShowWhen(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences p = Store.prefs(this);
        boolean continuous = p.getBoolean("monitoring", false)
                || (intent != null && intent.getBooleanExtra("continuous", false));
        try {
            startForeground(MONITOR_ID, notification(MONITOR).setContentTitle("Sen battery")
                .setContentText(continuous ? "Đang theo dõi pin mỗi 5 phút" : "Đang đọc pin tai nghe")
                .setOngoing(true).build());
        } catch (SecurityException e) {
            unavailable(this, "Cần quyền Bluetooth để theo dõi tai nghe.");
            stopSelf();
            return START_NOT_STICKY;
        }
        p.edit().putBoolean("monitoring", continuous).apply();
        handler.removeCallbacks(poll);
        if (active == null) read();
        return continuous ? START_STICKY : START_NOT_STICKY;
    }

    private void read() {
        SharedPreferences p = Store.prefs(this);
        String address = p.getString("address", "");
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        try {
            if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) throw new SecurityException();
            if (!BluetoothAdapter.checkBluetoothAddress(address) || adapter == null) {
                unavailable(this, adapter == null ? "Máy không hỗ trợ Bluetooth." : "Chọn tai nghe đã ghép đôi.");
                stopSelf();
                return;
            }
            if (!adapter.isEnabled()) {
                record(-1, -1, -1, "Bluetooth đang tắt.");
                schedule();
                return;
            }
            p.edit().putString("status", "Đang đọc pin…").apply();
            active = BluetoothReader.read(this, adapter.getRemoteDevice(address), (left, right, box, status) -> {
                if (destroyed) return;
                active = null;
                if (address.equals(p.getString("address", ""))) record(left, right, box, status);
                schedule();
            });
        } catch (SecurityException e) {
            unavailable(this, "Cần quyền Thiết bị ở gần để đọc pin.");
            stopSelf();
        }
    }

    private void schedule() {
        if (Store.prefs(this).getBoolean("monitoring", false)) handler.postDelayed(poll, INTERVAL);
        else stopSelf();
    }

    private void record(int left, int right, int box, String status) {
        SharedPreferences p = Store.prefs(this);
        int threshold = p.getInt("threshold", BatteryPolicy.DEFAULT_THRESHOLD);
        int old = p.getInt("alerted", 0);
        BatteryPolicy.Decision decision = BatteryPolicy.evaluate(threshold, old, left, right, box);
        int alerted = decision.recoveredMask;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (decision.newLowMask != 0 && postAlert(manager, decision.lowMask, left, right, box, threshold, false)) {
            alerted |= decision.newLowMask;
        } else if (decision.recoveredMask != old && decision.newLowMask == 0) {
            if (decision.lowMask == 0) manager.cancel(ALERT_ID);
            else {
                for (StatusBarNotification n : manager.getActiveNotifications()) {
                    if (n.getId() == ALERT_ID) {
                        postAlert(manager, decision.lowMask, left, right, box, threshold, true);
                    }
                }
            }
        }
        SharedPreferences.Editor edit = p.edit().putInt("left", left).putInt("right", right)
                .putInt("case", box).putString("status", status).putInt("alerted", alerted);
        if (left >= 0 || right >= 0 || box >= 0) {
            edit.putLong("time", System.currentTimeMillis());
        }
        edit.apply();
        BatteryWidget.updateAll(this);
    }

    private boolean postAlert(NotificationManager manager, int mask, int left, int right, int box,
                              int threshold, boolean silent) {
        if (!manager.areNotificationsEnabled()
                || manager.getNotificationChannel(ALERTS).getImportance() == NotificationManager.IMPORTANCE_NONE)
            return false;
        List<String> parts = new ArrayList<>();
        if ((mask & BatteryPolicy.LEFT) != 0) parts.add("Tai trái " + left + "%");
        if ((mask & BatteryPolicy.RIGHT) != 0) parts.add("tai phải " + right + "%");
        if ((mask & BatteryPolicy.CASE) != 0) parts.add("hộp " + box + "%");
        String message = String.join(" · ", parts);
        try {
            manager.notify(ALERT_ID, notification(ALERTS)
                .setContentTitle("Cần sạc · Pin dưới " + threshold + "%")
                .setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message))
                .setOnlyAlertOnce(silent).setAutoCancel(true).build());
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        running = false;
        destroyed = true;
        handler.removeCallbacks(poll);
        if (active != null) active.cancel();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
