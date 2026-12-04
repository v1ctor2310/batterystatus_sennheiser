package dev.senbattery;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

public final class MonitorService extends Service {
    private static final int MONITOR_ID = 1;
    private static final String MONITOR = "battery_monitor";
    private static final String ACTION_POLL = "dev.senbattery.ACTION_POLL";
    private static final long INTERVAL = 5 * 60_000L;
    private static final long CONNECT_READ_DELAY_MS = 1_500L;
    private static final long READ_WAKELOCK_TIMEOUT_MS = 20_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable delayedRead = this::readIfIdle;
    private BluetoothReader active;
    private PowerManager.WakeLock wakeLock;
    private PendingIntent pollAlarm;
    private boolean destroyed;
    private static boolean running;

    private final BroadcastReceiver pollReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!destroyed && Store.prefs(MonitorService.this).getBoolean("monitoring", false)) {
                readIfIdle();
            }
        }
    };

    private final BroadcastReceiver bluetoothReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (destroyed || intent == null) return;
            String action = intent.getAction();
            String selectedAddress = Store.prefs(MonitorService.this).getString("address", "");
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                    handler.removeCallbacks(delayedRead);
                    cancelActive();
                    BatteryReadings.recordFailure(MonitorService.this, "Bluetooth đang tắt.");
                } else if (state == BluetoothAdapter.STATE_ON && !selectedAddress.isEmpty()) {
                    scheduleQuickRead();
                }
                return;
            }
            BluetoothDevice device = bluetoothDeviceExtra(intent);
            if (device == null || !selectedAddress.equals(device.getAddress())) return;
            if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                scheduleQuickRead();
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                handler.removeCallbacks(delayedRead);
                if (active == null) {
                    BatteryReadings.recordFailure(MonitorService.this, "Tai nghe đã ngắt kết nối.");
                }
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                int bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                if (bond == BluetoothDevice.BOND_NONE) {
                    handler.removeCallbacks(delayedRead);
                    cancelActive();
                    BatteryReadings.recordFailure(MonitorService.this, "Tai nghe đã hủy ghép đôi.");
                    stop(MonitorService.this);
                }
            }
        }
    };

    // Both the service and activity access this on the main thread.
    public static boolean isRunning() { return running; }

    public static void start(Context context, boolean continuous) {
        start(context, continuous, false);
    }

    public static void start(Context context, boolean continuous, boolean manual) {
        try {
            context.startForegroundService(new Intent(context, MonitorService.class)
                    .putExtra("continuous", continuous)
                    .putExtra("manual", manual));
        } catch (IllegalStateException | SecurityException e) {
            String msg = e instanceof SecurityException
                    ? "Cần quyền Thiết bị ở gần để đọc pin."
                    : "Mở ứng dụng để tiếp tục theo dõi nền.";
            Store.prefs(context).edit().putString("status", msg).putBoolean("stale", true).apply();
            BatteryWidget.updateAll(context);
        }
    }

    public static void stop(Context context) {
        Store.prefs(context).edit().putBoolean("monitoring", false).apply();
        context.stopService(new Intent(context, MonitorService.class));
        BatteryWidget.updateAll(context);
    }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(MONITOR, "Theo dõi tai nghe",
                NotificationManager.IMPORTANCE_LOW));
        BatteryReadings.createAlertChannel(manager);

        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SenBattery:MonitorRead");
            wakeLock.setReferenceCounted(false);
        }
        pollAlarm = PendingIntent.getBroadcast(this, 0,
                new Intent(ACTION_POLL).setPackage(getPackageName()),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        registerReceiverCompat(pollReceiver, new IntentFilter(ACTION_POLL), false);
        IntentFilter btFilter = new IntentFilter();
        btFilter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        btFilter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        btFilter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        btFilter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        registerReceiverCompat(bluetoothReceiver, btFilter, true);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences p = Store.prefs(this);
        boolean manual = intent != null && intent.getBooleanExtra("manual", false);
        boolean continuous = p.getBoolean("monitoring", false)
                || (intent != null && intent.getBooleanExtra("continuous", false));
        try {
            startForeground(MONITOR_ID, BatteryReadings.notification(this, MONITOR).setContentTitle("Sen battery")
                    .setContentText(continuous ? "Đang theo dõi pin mỗi 5 phút" : "Đang đọc pin tai nghe")
                    .setOngoing(true).build());
        } catch (SecurityException e) {
            Store.prefs(this).edit().putString("status", "Cần quyền Thiết bị ở gần để theo dõi.")
                    .putBoolean("stale", true).apply();
            BatteryWidget.updateAll(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        p.edit().putBoolean("monitoring", continuous).apply();
        cancelNextPollAlarm();
        handler.removeCallbacks(delayedRead);
        if (manual) cancelActive();
        if (active == null) read();
        return continuous ? START_STICKY : START_NOT_STICKY;
    }

    private void readIfIdle() {
        if (active == null) read();
    }

    private void scheduleQuickRead() {
        handler.removeCallbacks(delayedRead);
        handler.postDelayed(delayedRead, CONNECT_READ_DELAY_MS);
    }

    @SuppressLint("MissingPermission")
    private void read() {
        SharedPreferences p = Store.prefs(this);
        String address = p.getString("address", "");
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        try {
            if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new SecurityException();
            }
            if (!BluetoothAdapter.checkBluetoothAddress(address) || adapter == null) {
                BatteryReadings.recordFailure(this,
                        adapter == null ? "Máy không hỗ trợ Bluetooth." : "Chọn tai nghe đã ghép đôi.");
                stopSelf();
                return;
            }
            if (!adapter.isEnabled()) {
                BatteryReadings.recordFailure(this, "Bluetooth đang tắt.");
                schedule();
                return;
            }
            BluetoothDevice device = adapter.getRemoteDevice(address);
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
                BatteryReadings.recordFailure(this, "Hãy ghép đôi Momentum TW3 trong Bluetooth.");
                if (p.getBoolean("monitoring", false)) {
                    p.edit().putBoolean("monitoring", false).apply();
                }
                stopSelf();
                return;
            }
            acquireWakeLock();
            p.edit().putString("status", "Đang đọc pin…").apply();
            active = BluetoothReader.read(this, device, (received, left, right, box, status) -> {
                releaseWakeLock();
                if (destroyed) return;
                active = null;
                if (address.equals(p.getString("address", ""))) {
                    if (received) BatteryReadings.record(this, left, right, box, status);
                    else BatteryReadings.recordFailure(this, status);
                }
                schedule();
            });
        } catch (SecurityException e) {
            releaseWakeLock();
            BatteryReadings.recordFailure(this, "Cần quyền Thiết bị ở gần để đọc pin.");
            stopSelf();
        }
    }

    private void schedule() {
        if (Store.prefs(this).getBoolean("monitoring", false)) {
            AlarmManager alarms = getSystemService(AlarmManager.class);
            if (alarms != null && pollAlarm != null) {
                alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + INTERVAL, pollAlarm);
            }
        } else {
            cancelNextPollAlarm();
            stopSelf();
        }
    }

    private void cancelNextPollAlarm() {
        AlarmManager alarms = getSystemService(AlarmManager.class);
        if (alarms != null && pollAlarm != null) alarms.cancel(pollAlarm);
    }

    private void cancelActive() {
        if (active != null) {
            active.cancel();
            active = null;
        }
        releaseWakeLock();
    }

    private void acquireWakeLock() {
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire(READ_WAKELOCK_TIMEOUT_MS);
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (RuntimeException ignored) {
                // Already released by timeout.
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerReceiverCompat(BroadcastReceiver receiver, IntentFilter filter, boolean exported) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, exported ? Context.RECEIVER_EXPORTED : Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice bluetoothDeviceExtra(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        running = false;
        destroyed = true;
        cancelNextPollAlarm();
        handler.removeCallbacks(delayedRead);
        cancelActive();
        try { unregisterReceiver(pollReceiver); } catch (IllegalArgumentException ignored) {}
        try { unregisterReceiver(bluetoothReceiver); } catch (IllegalArgumentException ignored) {}
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
