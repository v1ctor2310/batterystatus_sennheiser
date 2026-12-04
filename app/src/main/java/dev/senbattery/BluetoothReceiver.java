package dev.senbattery;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

import java.util.concurrent.atomic.AtomicBoolean;

/** Background Bluetooth and 10-minute alarm receiver without any foreground service notification. */
public final class BluetoothReceiver extends BroadcastReceiver {
    private static final long CONNECT_DEDUP_MS = 4_000L;
    private static volatile long lastConnectTriggerMs;

    static void resetConnectCooldown() {
        lastConnectTriggerMs = 0L;
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        String selectedAddress = Store.prefs(context).getString("address", "");

        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            BatteryWidget.updateAll(context);
            if (!selectedAddress.isEmpty()) {
                runAsync(context, 0, true);
            }
            return;
        }

        if (MonitorScheduler.ACTION_POLL.equals(action)) {
            runAsync(context, 0, true);
            return;
        }

        if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                resetConnectCooldown();
                MonitorScheduler.cancel(context);
                BatteryReadings.clearOnDisconnect(context, "BT off");
            } else if (state == BluetoothAdapter.STATE_ON && !selectedAddress.isEmpty()) {
                runAsync(context, 1_000, true);
            }
            return;
        }

        BluetoothDevice device = deviceExtra(intent);
        if (device == null || !selectedAddress.equals(device.getAddress())) return;

        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
            triggerConnectRead(context, 1_500);
        } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
            resetConnectCooldown();
            MonitorScheduler.cancel(context);
            BatteryReadings.clearOnDisconnect(context, "Disconnected");
        } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                || BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                triggerConnectRead(context, 1_200);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                resetConnectCooldown();
                MonitorScheduler.cancel(context);
                BatteryReadings.clearOnDisconnect(context, "Disconnected");
            }
        } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
            int bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
            if (bond == BluetoothDevice.BOND_NONE) {
                resetConnectCooldown();
                MonitorScheduler.cancel(context);
                BatteryReadings.clearOnDisconnect(context, "Not paired");
            }
        }
    }

    private void triggerConnectRead(Context context, long delayMs) {
        long now = SystemClock.elapsedRealtime();
        if (lastConnectTriggerMs > 0 && now - lastConnectTriggerMs < CONNECT_DEDUP_MS) {
            return;
        }
        lastConnectTriggerMs = now;
        runAsync(context, delayMs, false);
    }

    private void runAsync(Context context, long delayMs, boolean requireAudioProfile) {
        PendingResult pending = goAsync();
        AtomicBoolean finished = new AtomicBoolean(false);
        MonitorScheduler.pollIfConnected(context, delayMs, requireAudioProfile, () -> {
            if (finished.compareAndSet(false, true)) {
                pending.finish();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice deviceExtra(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }
}
