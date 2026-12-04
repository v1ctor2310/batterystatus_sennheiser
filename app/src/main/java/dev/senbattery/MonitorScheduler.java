package dev.senbattery;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Silent 10-minute polling coordinator with zero foreground service or persistent notification. */
public final class MonitorScheduler {
    static final String ACTION_POLL = "dev.senbattery.ACTION_POLL";
    static final long INTERVAL_MS = 10 * 60_000L;
    private static final int BACKGROUND_READ_TIMEOUT_S = 6;
    private static final int FOREGROUND_READ_TIMEOUT_S = 14;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static BluetoothReader activeForeground;
    private static BluetoothReader activeBackground;
    private static Runnable pendingBackgroundDelay;

    private MonitorScheduler() {}

    public static void scheduleNext(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + INTERVAL_MS, pollIntent(context));
    }

    public static void cancel(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms != null) alarms.cancel(pollIntent(context));
        if (pendingBackgroundDelay != null) {
            MAIN.removeCallbacks(pendingBackgroundDelay);
            pendingBackgroundDelay = null;
        }
        if (activeBackground != null) {
            activeBackground.cancel();
            activeBackground = null;
        }
    }

    private static PendingIntent pollIntent(Context context) {
        Intent intent = new Intent(context, BluetoothReceiver.class).setAction(ACTION_POLL);
        return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Foreground manual or on-resume refresh from MainActivity. */
    @SuppressLint("MissingPermission")
    public static void refreshFromUi(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences p = Store.prefs(app);
        String address = p.getString("address", "");
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            cancel(app);
            return;
        }
        BluetoothManager bm = app.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (Build.VERSION.SDK_INT >= 31 && app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            BatteryReadings.clearOnDisconnect(app, "Permission needed");
            cancel(app);
            return;
        }
        if (adapter == null || !adapter.isEnabled()) {
            BatteryReadings.clearOnDisconnect(app, "BT off");
            cancel(app);
            return;
        }
        BluetoothDevice device = adapter.getRemoteDevice(address);
        if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
            BatteryReadings.clearOnDisconnect(app, "Not paired");
            cancel(app);
            return;
        }
        if (activeForeground != null) {
            activeForeground.cancel();
            activeForeground = null;
        }
        if (activeBackground != null) {
            activeBackground.cancel();
            activeBackground = null;
        }
        p.edit().putString("status", "Reading…").apply();
        activeForeground = BluetoothReader.read(app, device, FOREGROUND_READ_TIMEOUT_S,
                (received, left, right, box, status) -> {
                    activeForeground = null;
                    if (!address.equals(p.getString("address", ""))) return;
                    if (received) {
                        BatteryReadings.record(app, left, right, box, status);
                        scheduleNext(app);
                    } else {
                        BatteryReadings.clearOnDisconnect(app, status);
                        cancel(app);
                    }
                });
    }

    /** Background poll/event check inside a BroadcastReceiver goAsync window. */
    @SuppressLint("MissingPermission")
    static void pollIfConnected(Context context, long delayMs, boolean requireAudioProfile, Runnable done) {
        Context app = context.getApplicationContext();
        SharedPreferences p = Store.prefs(app);
        String address = p.getString("address", "");
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            cancel(app);
            done.run();
            return;
        }
        if (Build.VERSION.SDK_INT >= 31 && app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            BatteryReadings.clearOnDisconnect(app, "Permission needed");
            cancel(app);
            done.run();
            return;
        }
        BluetoothManager bm = app.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            BatteryReadings.clearOnDisconnect(app, "BT off");
            cancel(app);
            done.run();
            return;
        }

        Runnable startStep = () -> {
            if (!requireAudioProfile) {
                runBackgroundRead(app, adapter, address, done);
                return;
            }
            if (adapter.getProfileConnectionState(BluetoothProfile.A2DP) != BluetoothAdapter.STATE_CONNECTED
                    && adapter.getProfileConnectionState(BluetoothProfile.HEADSET) != BluetoothAdapter.STATE_CONNECTED) {
                BatteryReadings.clearOnDisconnect(app, "Disconnected");
                cancel(app);
                done.run();
                return;
            }
            probeProfile(app, adapter, address, BluetoothProfile.HEADSET, done);
        };

        if (delayMs > 0) {
            if (pendingBackgroundDelay != null) MAIN.removeCallbacks(pendingBackgroundDelay);
            pendingBackgroundDelay = () -> {
                pendingBackgroundDelay = null;
                startStep.run();
            };
            MAIN.postDelayed(pendingBackgroundDelay, delayMs);
        } else {
            startStep.run();
        }
    }

    @SuppressLint("MissingPermission")
    private static void probeProfile(Context app, BluetoothAdapter adapter, String address,
                                     int profile, Runnable done) {
        adapter.getProfileProxy(app, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int p, BluetoothProfile proxy) {
                boolean matched = false;
                try {
                    for (BluetoothDevice d : proxy.getConnectedDevices()) {
                        if (address.equals(d.getAddress())) {
                            matched = true;
                            break;
                        }
                    }
                } catch (SecurityException ignored) {
                    matched = false;
                } finally {
                    adapter.closeProfileProxy(p, proxy);
                }
                if (matched) {
                    runBackgroundRead(app, adapter, address, done);
                } else if (profile == BluetoothProfile.HEADSET) {
                    probeProfile(app, adapter, address, BluetoothProfile.A2DP, done);
                } else {
                    BatteryReadings.clearOnDisconnect(app, "Disconnected");
                    cancel(app);
                    done.run();
                }
            }

            @Override public void onServiceDisconnected(int p) {}
        }, profile);
    }

    @SuppressLint("MissingPermission")
    private static void runBackgroundRead(Context app, BluetoothAdapter adapter, String address, Runnable done) {
        SharedPreferences prefs = Store.prefs(app);
        if (!address.equals(prefs.getString("address", "")) || !adapter.isEnabled()) {
            BatteryReadings.clearOnDisconnect(app, "Disconnected");
            cancel(app);
            done.run();
            return;
        }
        BluetoothDevice device = adapter.getRemoteDevice(address);
        if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
            BatteryReadings.clearOnDisconnect(app, "Not paired");
            cancel(app);
            done.run();
            return;
        }
        if (activeBackground != null) {
            activeBackground.cancel();
            activeBackground = null;
        }
        activeBackground = BluetoothReader.read(app, device, BACKGROUND_READ_TIMEOUT_S,
                (received, left, right, box, status) -> {
                    activeBackground = null;
                    try {
                        if (address.equals(prefs.getString("address", ""))) {
                            if (received) {
                                BatteryReadings.record(app, left, right, box, status);
                                scheduleNext(app);
                            } else {
                                BluetoothReceiver.resetConnectCooldown();
                                BatteryReadings.clearOnDisconnect(app, status);
                                cancel(app);
                            }
                        }
                    } finally {
                        done.run();
                    }
                });
    }
}
