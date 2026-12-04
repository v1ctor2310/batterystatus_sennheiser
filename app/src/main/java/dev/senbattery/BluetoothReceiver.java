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

import java.util.concurrent.atomic.AtomicBoolean;

/** Background Bluetooth and 10-minute alarm receiver without any foreground service notification. */
public final class BluetoothReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        String selectedAddress = Store.prefs(context).getString("address", "");

        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            BatteryWidget.updateAll(context);
            if (!selectedAddress.isEmpty()) {
                runAsync(context, 0);
            }
            return;
        }

        if (MonitorScheduler.ACTION_POLL.equals(action)) {
            runAsync(context, 0);
            return;
        }

        if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                MonitorScheduler.cancel(context);
                BatteryReadings.clearOnDisconnect(context, "BT off");
            } else if (state == BluetoothAdapter.STATE_ON && !selectedAddress.isEmpty()) {
                runAsync(context, 1_000);
            }
            return;
        }

        BluetoothDevice device = deviceExtra(intent);
        if (device == null || !selectedAddress.equals(device.getAddress())) return;

        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
            runAsync(context, 1_200);
        } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
            MonitorScheduler.cancel(context);
            BatteryReadings.clearOnDisconnect(context, "Disconnected");
        } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                || BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                runAsync(context, 1_000);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                MonitorScheduler.cancel(context);
                BatteryReadings.clearOnDisconnect(context, "Disconnected");
            }
        } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
            int bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
            if (bond == BluetoothDevice.BOND_NONE) {
                MonitorScheduler.cancel(context);
                BatteryReadings.clearOnDisconnect(context, "Not paired");
            }
        }
    }

    private void runAsync(Context context, long delayMs) {
        PendingResult pending = goAsync();
        AtomicBoolean finished = new AtomicBoolean(false);
        MonitorScheduler.pollIfConnected(context, delayMs, () -> {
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
