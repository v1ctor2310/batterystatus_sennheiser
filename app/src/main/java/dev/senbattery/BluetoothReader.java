package dev.senbattery;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.ProtocolException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** A single cancellable read from the selected, paired device. No scanning or pairing. */
public final class BluetoothReader {
    public interface Callback {
        /**
         * Called on the main thread.
         * When received is false, the connection or protocol failed and stored levels should be kept.
         * When received is true, -1 indicates the device did not report that component.
         */
        void onResult(boolean received, int left, int right, int caseLevel, String status);
    }

    static final UUID SERVICE = UUID.fromString("a2129ff3-081b-4c45-8afe-469d9c4842ec");
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor();
    private static final ExecutorService CLOSER = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final Callback callback;
    private ScheduledFuture<?> timeout;
    private BluetoothSocket socket;
    private boolean finished;

    private BluetoothReader(Callback callback) {
        this.callback = callback;
    }

    public static BluetoothReader read(Context context, BluetoothDevice device, Callback callback) {
        BluetoothReader reader = new BluetoothReader(callback);
        Context app = context.getApplicationContext();
        reader.timeout = TIMER.schedule(() -> reader.fail("Tai nghe chưa phản hồi. Hãy mở hộp và thử lại."),
                15, TimeUnit.SECONDS);
        new Thread(() -> reader.run(app, device), "Sen battery Bluetooth").start();
        return reader;
    }

    @SuppressLint("MissingPermission")
    private void run(Context context, BluetoothDevice device) {
        try {
            if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                fail("Cần quyền Thiết bị ở gần.");
                return;
            }
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            if (manager == null || manager.getAdapter() == null || !manager.getAdapter().isEnabled()) {
                fail("Bluetooth đang tắt.");
                return;
            }
            if (device == null || device.getBondState() != BluetoothDevice.BOND_BONDED) {
                fail("Hãy ghép đôi và chọn Momentum TW3.");
                return;
            }

            BluetoothSocket connected = openConnectedSocket(device);
            try {
                int[] levels = GaiaBattery.query(connected.getInputStream(), connected.getOutputStream());
                String status = "Đã cập nhật";
                if (levels[0] < 0 && levels[1] < 0 && levels[2] < 0) {
                    status = "Tai nghe chưa báo mức pin.";
                } else if (levels[0] < 0 || levels[1] < 0 || levels[2] < 0) {
                    status = "Một số bộ phận chưa báo pin.";
                }
                finish(true, levels[0], levels[1], levels[2], status);
            } finally {
                closeAsync(connected);
            }
        } catch (SecurityException e) {
            fail("Cần quyền Thiết bị ở gần.");
        } catch (ProtocolException e) {
            fail("Tai nghe chưa cung cấp dữ liệu pin riêng hợp lệ.");
        } catch (IOException | IllegalStateException e) {
            fail("Không kết nối được. Hãy mở hộp hoặc đóng Smart Control.");
        }
    }

    @SuppressLint("MissingPermission")
    private BluetoothSocket openConnectedSocket(BluetoothDevice device) throws IOException {
        try {
            return connectOnce(device.createRfcommSocketToServiceRecord(SERVICE));
        } catch (IOException firstError) {
            synchronized (this) {
                if (finished) throw firstError;
            }
            // Some Samsung firmware / SDP states succeed via insecure RFCOMM on already-bonded earbuds.
            return connectOnce(device.createInsecureRfcommSocketToServiceRecord(SERVICE));
        }
    }

    @SuppressLint("MissingPermission")
    private BluetoothSocket connectOnce(BluetoothSocket link) throws IOException {
        synchronized (this) {
            if (finished) {
                closeAsync(link);
                throw new IOException("Cancelled");
            }
            socket = link;
        }
        try {
            link.connect();
            return link;
        } catch (IOException | SecurityException | IllegalStateException e) {
            synchronized (this) {
                if (socket == link) socket = null;
            }
            closeAsync(link);
            throw e;
        }
    }

    /** Releases the socket and suppresses an outstanding read's callback. */
    public void cancel() {
        finish(false, -1, -1, -1, null);
    }

    private void fail(String message) {
        finish(false, -1, -1, -1, message);
    }

    private void finish(boolean received, int left, int right, int chargingCase, String status) {
        BluetoothSocket closing;
        synchronized (this) {
            if (finished) return;
            finished = true;
            if (timeout != null) timeout.cancel(false);
            closing = socket;
            socket = null;
        }
        if (status != null) {
            MAIN.post(() -> callback.onResult(received, left, right, chargingCase, status));
        }
        closeAsync(closing);
    }

    private static void closeAsync(BluetoothSocket closing) {
        if (closing == null) return;
        CLOSER.execute(() -> {
            try {
                // BluetoothSocket.close can block on Samsung drivers; never run it on main/timer threads.
                closing.close();
            } catch (IOException ignored) {
                // The radio may have already closed it.
            }
        });
    }
}
