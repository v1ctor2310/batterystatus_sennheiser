package dev.senbattery;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final int REQUEST_CONNECT = 1;
    private static final int REQUEST_NOTIFICATIONS = 2;
    private static final int SELECT = 1;
    private static final int REFRESH = 2;
    private static final int MONITOR = 3;
    private static final int ALERTS_ONLY = 4;
    private static final long AUTO_REFRESH_COOLDOWN_MS = 15_000L;

    private final TextView[] levels = new TextView[3];
    private static final String[] KEYS = {"left", "right", "case"};
    private static final String[] LABELS = {"Tai trái", "Tai phải", "Hộp sạc"};
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable repaint = this::render;
    private final Runnable refreshAfterThreshold = () -> {
        if (!prefs().getString("address", "").isEmpty() && hasConnect()) {
            try {
                BluetoothAdapter adapter = adapter();
                if (adapter != null && adapter.isEnabled()) startReading(false, false);
            } catch (SecurityException ignored) {
                render();
            }
        }
    };
    private int pending;
    private boolean rendering;
    private boolean dragging;
    private long lastAutoRefreshMs;
    private SeekBar slider;
    private Switch monitor;
    private Button alertSettings;
    private Button batteryFix;
    private AlertDialog activeDialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        applySystemBars();
        if (state != null) pending = state.getInt("pending_action");
        buildBatteryCells();
        slider = findViewById(R.id.threshold_slider);
        monitor = findViewById(R.id.monitor_switch);
        alertSettings = findViewById(R.id.alert_permissions);
        batteryFix = findViewById(R.id.battery_restriction_fix);
        findViewById(R.id.pin_widget).setOnClickListener(v -> pinWidget());
        findViewById(R.id.minimize_app).setOnClickListener(v -> moveTaskToBack(true));
        findViewById(R.id.choose_device).setOnClickListener(v -> requestAction(SELECT));
        findViewById(R.id.refresh).setOnClickListener(v -> requestAction(REFRESH));
        findViewById(R.id.threshold_minus).setOnClickListener(v -> stepThreshold(-1));
        findViewById(R.id.threshold_plus).setOnClickListener(v -> stepThreshold(1));
        alertSettings.setOnClickListener(v -> requestNotifications(ALERTS_ONLY));
        batteryFix.setOnClickListener(v -> openAppDetails());
        monitor.setOnCheckedChangeListener((v, checked) -> {
            if (rendering) return;
            if (checked) {
                render();
                requestAction(MONITOR);
            } else {
                MonitorService.stop(this);
                render();
            }
        });
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int clamped = Math.max(1, Math.min(100, progress));
                setText(R.id.threshold_value, clamped + "%");
                if (fromUser && !dragging) saveThreshold(clamped);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                saveThreshold(Math.max(1, Math.min(100, bar.getProgress())));
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void applySystemBars() {
        View screenRoot = findViewById(R.id.screen);
        final int baseLeft = screenRoot.getPaddingLeft();
        final int baseTop = screenRoot.getPaddingTop();
        final int baseRight = screenRoot.getPaddingRight();
        final int baseBottom = screenRoot.getPaddingBottom();
        screenRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(baseLeft + left, baseTop + top, baseRight + right, baseBottom + bottom);
            return insets;
        });
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }
    }

    private SharedPreferences prefs() { return Store.prefs(this); }

    private void stepThreshold(int delta) {
        int current = prefs().getInt("threshold", BatteryPolicy.DEFAULT_THRESHOLD);
        int next = Math.max(1, Math.min(100, current + delta));
        if (next == current) return;
        slider.setProgress(next);
        setText(R.id.threshold_value, next + "%");
        saveThreshold(next);
    }

    private void saveThreshold(int level) {
        if (prefs().getInt("threshold", BatteryPolicy.DEFAULT_THRESHOLD) == level) return;
        Store.setThreshold(this, level);
        handler.removeCallbacks(refreshAfterThreshold);
        handler.postDelayed(refreshAfterThreshold, 450);
    }

    @Override protected void onResume() {
        super.onResume();
        prefs().registerOnSharedPreferenceChangeListener(this);
        render();
        boolean selected = !prefs().getString("address", "").isEmpty();
        if (selected && hasConnect()) {
            try {
                BluetoothAdapter adapter = adapter();
                if (prefs().getBoolean("monitoring", false) && !MonitorService.isRunning()) {
                    startReading(true, false);
                } else if (adapter != null && adapter.isEnabled()
                        && System.currentTimeMillis() - lastAutoRefreshMs > AUTO_REFRESH_COOLDOWN_MS) {
                    lastAutoRefreshMs = System.currentTimeMillis();
                    startReading(false, false);
                }
            } catch (SecurityException ignored) {
                render();
            }
        }
    }

    @Override protected void onPause() {
        prefs().unregisterOnSharedPreferenceChangeListener(this);
        handler.removeCallbacks(repaint);
        handler.removeCallbacks(refreshAfterThreshold);
        super.onPause();
    }

    @Override protected void onDestroy() {
        dismissDialog();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("pending_action", pending);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences ignored, String key) {
        handler.removeCallbacks(repaint);
        handler.post(repaint);
    }

    private void buildBatteryCells() {
        LinearLayout row = findViewById(R.id.battery_cells);
        int[] icons = {R.drawable.ic_left, R.drawable.ic_right, R.drawable.ic_case};
        for (int i = 0; i < levels.length; i++) {
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            column.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            ImageView icon = new ImageView(this);
            icon.setImageResource(icons[i]);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            column.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView percent = cellText(32);
            percent.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            percent.setMaxLines(1);
            percent.setAutoSizeTextTypeUniformWithConfiguration(16, 32, 1, TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams valueSize = new LinearLayout.LayoutParams(-1, -2);
            valueSize.topMargin = dp(8);
            percent.setMinHeight(dp(40));
            column.addView(percent, valueSize);
            TextView caption = cellText(14);
            caption.setText(LABELS[i]);
            column.addView(caption);
            levels[i] = percent;
            row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    private TextView cellText(int size) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setTextColor(Color.WHITE);
        view.setGravity(Gravity.CENTER);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private void render() {
        SharedPreferences data = prefs();
        rendering = true;
        boolean selected = !data.getString("address", "").isEmpty();
        String name = data.getString("name", "");
        setText(R.id.device_name, selected ? (name.isEmpty() ? "Tai nghe đã chọn" : name) : "Chưa chọn tai nghe");
        for (int i = 0; i < levels.length; i++) {
            int value = data.getInt(KEYS[i], -1);
            boolean known = selected && value >= 0 && value <= 100;
            levels[i].setText(known ? value + "%" : "—");
            ((View) levels[i].getParent()).setContentDescription(
                    LABELS[i] + ", " + (known ? value + " phần trăm" : "chưa có dữ liệu"));
        }
        String status = data.getString("status", "");
        setText(R.id.reading_status, selected ? (status.isEmpty() ? "Chưa có dữ liệu pin." : status)
                : "Chọn Momentum TW3 đã ghép đôi trong cài đặt Bluetooth.");
        long time = data.getLong("time", 0);
        TextView date = findViewById(R.id.reading_time);
        date.setVisibility(selected && time > 0 ? View.VISIBLE : View.GONE);
        if (time > 0) date.setText(getString(R.string.last_read_at, DateFormat.getDateTimeInstance(
                DateFormat.SHORT, DateFormat.SHORT).format(new Date(time))));
        Button read = findViewById(R.id.refresh);
        read.setEnabled(selected);
        if (!dragging) {
            int threshold = data.getInt("threshold", BatteryPolicy.DEFAULT_THRESHOLD);
            slider.setProgress(threshold);
            setText(R.id.threshold_value, threshold + "%");
        }
        monitor.setChecked(data.getBoolean("monitoring", false));
        alertSettings.setVisibility(alertsAvailable() ? View.GONE : View.VISIBLE);
        batteryFix.setVisibility(isBackgroundRestricted() ? View.VISIBLE : View.GONE);
        rendering = false;
    }

    private boolean isBackgroundRestricted() {
        if (Build.VERSION.SDK_INT < 28) return false;
        ActivityManager am = getSystemService(ActivityManager.class);
        return am != null && am.isBackgroundRestricted();
    }

    private void setText(int id, String value) { ((TextView) findViewById(id)).setText(value); }

    private BluetoothAdapter adapter() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    private boolean hasConnect() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean needsNotificationPermission() {
        return Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED;
    }

    private boolean alertsAvailable() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel channel = nm.getNotificationChannel("battery_alerts");
        return !needsNotificationPermission() && nm.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private void requestAction(int action) {
        if (adapter() == null) {
            message("Thiết bị này không có bộ điều hợp Bluetooth.");
            return;
        }
        if (!hasConnect()) {
            pending = action;
            if (previouslyDenied("connect") && !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
                appSettings("Cho phép “Thiết bị ở gần” để đọc pin tai nghe đã ghép đôi.");
                return;
            }
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST_CONNECT);
            return;
        }
        try {
            if (!adapter().isEnabled()) {
                showDialog(new AlertDialog.Builder(this).setTitle("Bluetooth đang tắt")
                        .setMessage("Bật Bluetooth và kết nối Momentum TW3 rồi thử đọc lại.")
                        .setNeutralButton("Đóng", null).setPositiveButton("Mở Bluetooth",
                                (d, w) -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))));
            } else if (action == SELECT) {
                chooseDevice(false);
            } else if (prefs().getString("address", "").isEmpty()) {
                message("Hãy chọn tai nghe trước khi bật theo dõi.");
                chooseDevice(action == MONITOR);
            } else if (action == MONITOR) {
                requestNotifications(MONITOR);
            } else {
                startReading(false, true);
            }
        } catch (SecurityException e) {
            message("Quyền Bluetooth vừa thay đổi. Hãy cấp quyền rồi thử lại.");
        }
    }

    private void chooseDevice(boolean startMonitoringAfterChoice) throws SecurityException {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) throw new SecurityException();
        List<BluetoothDevice> bonded = new ArrayList<>(adapter().getBondedDevices());
        bonded.sort(Comparator.comparing((BluetoothDevice d) -> !isLikelySennheiser(d))
                .thenComparing(this::deviceLabel, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(BluetoothDevice::getAddress));
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Tai nghe đã ghép đôi")
                .setNegativeButton("Đóng", null)
                .setNeutralButton("Mở Bluetooth", (d, w) -> open(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        if (bonded.isEmpty()) {
            dialog.setMessage("Ghép đôi Momentum TW3 trong cài đặt Bluetooth rồi quay lại đây.");
        } else {
            String[] labels = new String[bonded.size()];
            for (int i = 0; i < labels.length; i++)
                labels[i] = deviceLabel(bonded.get(i)) + "\n" + bonded.get(i).getAddress();
            dialog.setItems(labels, (d, index) -> {
                try {
                    BluetoothDevice device = bonded.get(index);
                    String address = device.getAddress();
                    if (!address.equals(prefs().getString("address", ""))) {
                        MonitorService.stop(this);
                        Store.select(this, address, deviceLabel(device));
                    }
                    if (startMonitoringAfterChoice) requestNotifications(MONITOR);
                    else startReading(false, true);
                } catch (SecurityException e) {
                    message("Cần cấp quyền Thiết bị ở gần để chọn tai nghe.");
                }
            });
        }
        showDialog(dialog);
    }

    private boolean isLikelySennheiser(BluetoothDevice device) {
        String lower = deviceLabel(device).toLowerCase(Locale.ROOT);
        if (lower.contains("momentum") || lower.contains("mtw3") || lower.contains("sennheiser")) {
            return true;
        }
        try {
            ParcelUuid[] uuids = device.getUuids();
            if (uuids != null) {
                for (ParcelUuid uuid : uuids) {
                    if (BluetoothReader.SERVICE.equals(uuid.getUuid())) return true;
                }
            }
        } catch (SecurityException ignored) {
            return false;
        }
        return false;
    }

    private String deviceLabel(BluetoothDevice device) {
        String name;
        try {
            name = device.getName();
        } catch (SecurityException e) {
            name = null;
        }
        return name == null || name.trim().isEmpty() ? "Thiết bị Bluetooth" : name;
    }

    private void startReading(boolean continuous, boolean manual) {
        try {
            MonitorService.start(this, continuous, manual);
        } catch (SecurityException | IllegalStateException e) {
            message("Chưa thể bắt đầu đọc pin. Hãy kiểm tra Bluetooth rồi thử lại.");
        }
    }

    private void requestNotifications(int action) {
        if (needsNotificationPermission()) {
            if (!previouslyDenied("notifications") || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                pending = action;
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
                return;
            }
        }
        if (action == MONITOR) startReading(true, true);
        if (!alertsAvailable()) {
            if (action == ALERTS_ONLY) openNotificationSettings();
            else message("Đang theo dõi pin. Bật thông báo trong cài đặt để nhận cảnh báo.");
        }
    }

    private boolean previouslyDenied(String permission) {
        return getPreferences(Context.MODE_PRIVATE).getBoolean(permission, false);
    }

    @Override public void onRequestPermissionsResult(int request, String[] perms, int[] results) {
        super.onRequestPermissionsResult(request, perms, results);
        int action = pending;
        pending = 0;
        if (results.length == 0) return;
        boolean denied = results[0] != PackageManager.PERMISSION_GRANTED;
        if (request == REQUEST_CONNECT) {
            getPreferences(Context.MODE_PRIVATE).edit().putBoolean("connect", denied).apply();
            if (denied) message("Không thể đọc tai nghe khi thiếu quyền Thiết bị ở gần.");
            else if (action != 0) requestAction(action);
        } else if (request == REQUEST_NOTIFICATIONS) {
            getPreferences(Context.MODE_PRIVATE).edit().putBoolean("notifications", denied).apply();
            if (action == MONITOR) startReading(true, true);
            if (denied) message("Bạn vẫn xem được pin. Cần quyền thông báo để nhận cảnh báo sạc.");
            render();
        }
    }

    private void openNotificationSettings() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel channel = nm.getNotificationChannel("battery_alerts");
        boolean channelBlocked = nm.areNotificationsEnabled() && channel != null
                && channel.getImportance() == NotificationManager.IMPORTANCE_NONE;
        Intent settings = new Intent(channelBlocked ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                : Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        if (channelBlocked) settings.putExtra(Settings.EXTRA_CHANNEL_ID, channel.getId());
        open(settings);
    }

    private void openAppDetails() {
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    private void appSettings(String detail) {
        showDialog(new AlertDialog.Builder(this).setTitle("Quyền Bluetooth").setMessage(detail)
                .setNegativeButton("Đóng", null).setPositiveButton("Mở cài đặt",
                        (d, w) -> openAppDetails()));
    }

    private void showDialog(AlertDialog.Builder builder) {
        dismissDialog();
        activeDialog = builder.show();
    }

    private void dismissDialog() {
        if (activeDialog != null) {
            if (activeDialog.isShowing()) activeDialog.dismiss();
            activeDialog = null;
        }
    }

    private void pinWidget() {
        AppWidgetManager wm = getSystemService(AppWidgetManager.class);
        if (wm != null && wm.isRequestPinAppWidgetSupported()) {
            try {
                if (wm.requestPinAppWidget(new ComponentName(this, BatteryWidget.class), null, null)) return;
            } catch (IllegalStateException | SecurityException ignored) {
                // Launchers can restrict pinning. Their widget picker is still available.
            }
        }
        message("Nhấn giữ màn hình chính, chọn Widget, rồi chọn Sen battery.");
    }

    private void open(Intent intent) {
        try { startActivity(intent); }
        catch (ActivityNotFoundException e) { message("Hãy mở mục này trong Cài đặt của điện thoại."); }
    }

    private void message(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
}
