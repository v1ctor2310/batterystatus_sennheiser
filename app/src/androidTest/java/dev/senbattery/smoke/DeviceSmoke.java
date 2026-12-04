package dev.senbattery.smoke;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.service.notification.StatusBarNotification;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;
import android.widget.TextView;

import dev.senbattery.AlertSmoke;
import dev.senbattery.BatteryWidget;
import dev.senbattery.MainActivity;
import dev.senbattery.MonitorService;
import dev.senbattery.R;
import dev.senbattery.Store;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;

/** Run on a fresh API 35 test emulator via scripts/test-device.sh. */
public final class DeviceSmoke extends Instrumentation {
    private String scenario;
    private Context context;
    private Activity screen;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        scenario = args.getString("scenario", "");
        start();
    }

    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            context = getTargetContext();
            launch();
            if ("permissions".equals(scenario)) checkDenials();
            else if ("components".equals(scenario)) checkComponents();
            else throw new AssertionError("Unknown scenario: " + scenario);
            report.putString(REPORT_KEY_STREAMRESULT, "\nPASS " + scenario + "\n");
            finish(Activity.RESULT_OK, report);
        } catch (Throwable failure) {
            report.putString(REPORT_KEY_STREAMRESULT, "\n" + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, report);
        }
    }

    private void launch() {
        screen = startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
    }

    private <T> T main(Callable<T> op) {
        FutureTask<T> task = new FutureTask<>(op);
        runOnMainSync(task);
        try { return task.get(); }
        catch (Exception e) { throw new AssertionError(e); }
    }

    private void expect(boolean passed, String detail) {
        if (!passed) throw new AssertionError(detail);
    }

    private void await(String detail, BooleanSupplier predicate) {
        long end = SystemClock.elapsedRealtime() + 35_000;
        while (SystemClock.elapsedRealtime() < end) {
            if (predicate.getAsBoolean()) return;
            SystemClock.sleep(150);
        }
        throw new AssertionError(detail);
    }

    private String text(View root, int id) {
        return main(() -> ((TextView) root.findViewById(id)).getText().toString());
    }

    private AccessibilityNodeInfo denyButton(AccessibilityNodeInfo node) {
        if (node == null) return null;
        String id = node.getViewIdResourceName();
        if (id != null && id.endsWith(":id/permission_deny_button")) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = denyButton(node.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    private void denyPermission(int id, String preference) {
        main(() -> screen.findViewById(id).performClick());
        await("Runtime permission denial button for " + preference, () -> {
            AccessibilityNodeInfo button = denyButton(getUiAutomation().getRootInActiveWindow());
            return button != null && button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        });
        await("Denied permission reported to app: " + preference,
                () -> screen.getPreferences(Context.MODE_PRIVATE).getBoolean(preference, false));
    }

    private void checkDenials() {
        android.accessibilityservice.AccessibilityServiceInfo info = getUiAutomation().getServiceInfo();
        info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        getUiAutomation().setServiceInfo(info);
        expect(text(screen.getWindow().getDecorView(), R.id.threshold_value).equals("30%"), "Default 30%");
        expect(!main(() -> screen.findViewById(R.id.refresh).isEnabled()), "Refresh before selection");
        expect(main(() -> screen.findViewById(R.id.minimize_app) != null), "Minimize button visible");
        denyPermission(R.id.choose_device, "connect");
        denyPermission(R.id.alert_permissions, "notifications");
        expect(!Store.prefs(context).getBoolean("monitoring", false), "Unexpected monitoring after denial");
        AlertSmoke.checkDenied(context);
    }

    private void checkComponents() {
        SharedPreferences prefs = Store.prefs(context);
        SeekBar threshold = screen.findViewById(R.id.threshold_slider);
        Bundle value = new Bundle();
        value.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 42);
        expect(main(() -> threshold.performAccessibilityAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), value)), "Set slider");
        expect(prefs.getInt("threshold", -1) == 42, "Threshold stored");
        main(() -> screen.findViewById(R.id.threshold_minus).performClick());
        expect(prefs.getInt("threshold", -1) == 41, "Threshold stepped down");
        main(() -> screen.findViewById(R.id.threshold_plus).performClick());
        expect(prefs.getInt("threshold", -1) == 42, "Threshold stepped up");
        main(() -> { screen.recreate(); return null; });
        waitForIdleSync();
        main(() -> { screen.finish(); return null; });
        waitForIdleSync();
        launch();
        expect(text(screen.getWindow().getDecorView(), R.id.threshold_value).equals("42%"),
                "Threshold after reopening");

        AppWidgetManager manager = context.getSystemService(AppWidgetManager.class);
        AppWidgetHost host = main(() -> new AppWidgetHost(context, 0x53454E));
        try {
            int id = host.allocateAppWidgetId();
            expect(manager.bindAppWidgetIdIfAllowed(id, new ComponentName(context, BatteryWidget.class)),
                    "Bind widget (grant the emulator appwidget permission)");
            main(() -> { host.startListening(); return null; });
            AppWidgetHostView widget = main(() -> host.createView(screen, id, manager.getAppWidgetInfo(id)));
            BatteryWidget.updateAll(context);
            await("Initial unknown widget levels", () -> widgetLevels(widget, "—", "—", "—"));
            Store.select(context, "02:00:00:00:00:01", "Smoke fixture");
            AlertSmoke.recordFixture(context, 29, 80, -1, "Đã cập nhật");
            await("Distinct fixture levels on bound widget", () -> widgetLevels(widget, "29%", "80%", "—"));

            BluetoothAdapter adapter = context.getSystemService(BluetoothManager.class).getAdapter();
            expect(adapter != null && !adapter.isEnabled(), "Expected disabled Bluetooth on emulator");
            MonitorService.start(screen, true);
            await("Foreground monitor reports Bluetooth disabled", () -> prefs.getBoolean("monitoring", false)
                    && prefs.getString("status", "").contains("Bluetooth đang tắt"));
            await("Widget preserves last readings and shows Bluetooth status",
                    () -> widgetLevels(widget, "29%", "80%", "—")
                            && widgetFooterContains(widget, "Bluetooth tắt"));
            NotificationManager notifications = context.getSystemService(NotificationManager.class);
            expect(notifications.getNotificationChannel("battery_alerts") != null, "Charge alert channel");
            await("Charge alert triggered at 29% < 42%", () -> hasNotification(notifications, 2));
            await("Foreground notification", () -> hasNotification(notifications, 1));
            MonitorService.stop(screen);
            await("Monitor notification removed", () -> !hasNotification(notifications, 1));
            expect(hasNotification(notifications, 2), "Stopping monitor must keep unread low-battery alert");
        } finally {
            main(() -> { host.stopListening(); return null; });
            host.deleteHost();
        }
        AlertSmoke.checkGranted(context);
    }

    private boolean widgetLevels(AppWidgetHostView view, String left, String right, String box) {
        return main(() -> {
            TextView l = view.findViewById(R.id.widget_left_level);
            TextView r = view.findViewById(R.id.widget_right_level);
            TextView c = view.findViewById(R.id.widget_case_level);
            return l != null && r != null && c != null && left.contentEquals(l.getText())
                    && right.contentEquals(r.getText()) && box.contentEquals(c.getText());
        });
    }

    private boolean hasNotification(NotificationManager notifications, int id) {
        for (StatusBarNotification sbn : notifications.getActiveNotifications()) {
            if (sbn.getId() == id) return true;
        }
        return false;
    }

    private boolean widgetFooterContains(AppWidgetHostView view, String expected) {
        return main(() -> {
            TextView footer = view.findViewById(R.id.widget_time);
            return footer != null && footer.getText() != null && footer.getText().toString().contains(expected);
        });
    }
}
