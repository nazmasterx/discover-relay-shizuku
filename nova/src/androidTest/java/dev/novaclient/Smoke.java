package dev.novaclient;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Disposable emulator only. Tests real Android windows, not the closed-source launcher. */
public final class Smoke extends Instrumentation implements Panel.Listener {
    private String handoff = "not attempted";
    private Activity host;
    private Panel panel;
    private volatile float last;
    private volatile int samples;
    private volatile boolean unavailable;

    @Override public void onCreate(Bundle options) { super.onCreate(options); start(); }
    @Override public void progress(float p) { last = p; samples++; }
    @Override public void unavailable() { unavailable = true; }
    private void require(boolean good, String what) {
        if (!good) throw new AssertionError(what);
    }
    private void ui(Runnable r) {
        AtomicReference<Throwable> error = new AtomicReference<>();
        runOnMainSync(() -> {
            try { r.run(); } catch (Throwable t) { error.set(t); }
        });
        if (error.get() != null) throw new AssertionError("UI check", error.get());
    }
    private void until(BooleanSupplier check, String message) {
        long limit = SystemClock.uptimeMillis() + 5000;
        while (!check.getAsBoolean() && SystemClock.uptimeMillis() < limit)
            SystemClock.sleep(30);
        require(check.getAsBoolean() && !unavailable, message);
    }
    private void exercise() {
        require(Settings.canDrawOverlays(getTargetContext()), "permission");
        host = startActivitySync(new Intent(getTargetContext(), StatusActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        ui(() -> {
            require(Provider.mode(host) == Provider.APP, "fresh install defaults to Google app");
            panel = new Panel(host, this);
            require(panel.mount(), "addView");
            require(!panel.isVisible(), "hidden at attach");
        });
        for (int i=0;i<10;i++) {
            ui(() -> {
                panel.start();
                require(panel.isVisible(), "gesture should be visible");
                long now = SystemClock.uptimeMillis();
                for (int j=0; j<=30; j++) panel.move(j / 500f, now);
            });
            until(() -> last > 0, "partial swipe");
            ui(panel::end);
            until(() -> last == 0, "cancel returns home");
            ui(() -> require(!panel.isVisible(), "no stuck window"));
        }
        ui(() -> {
            Provider.setMode(host, Provider.NEWS);
            panel.start();
            panel.move(.88f, SystemClock.uptimeMillis());
            panel.end();
        });
        until(() -> last == 1f, "web panel settles");
        ui(() -> {
            require(panel.isVisible(), "settled");
            panel.resumed(false);
            require(!panel.isVisible(), "hide on pause");
            panel.resumed(true);
            require(!panel.isVisible(), "resume cannot open panel by itself");
            panel.open(false);
            require(last == 1f, "immediate open");
            panel.close();
        });
        until(() -> last == 0, "animated dismissal");
        ui(() -> {
            panel.trim();
            Provider.setMode(host, Provider.WEB);
            panel.open(false);
            require(panel.isVisible(), "web panel after trim");
            panel.hide();
            panel.destroy();
            panel.destroy();
            require(!panel.isVisible(), "idempotent teardown");
            panel = null;
            Provider.setMode(host, Provider.APP);
        });
        require(!unavailable && samples >= 24, "callbacks");
    }
    private void checkAppHandoff() {
        if (host.getPackageManager().getLaunchIntentForPackage(Provider.GOOGLE) == null) {
            handoff = "Google app absent on system image";
            return;
        }
        // Put our settings activity in the background. Only the temporary window
        // is visible, as it would be when using Nova. No real account is used.
        android.app.UiAutomation automation = getUiAutomation();
        require(automation.performGlobalAction(
            android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME), "return home");
        until(() -> !host.hasWindowFocus(), "settings still visible");
        SystemClock.sleep(800);
        ui(() -> {
            panel = new Panel(getTargetContext(), this);
            require(panel.mount(), "mount for app handoff");
            panel.start();
            panel.move(0.8f, SystemClock.uptimeMillis());
        });
        until(() -> last >= .75f, "handoff gesture");
        SystemClock.sleep(160);
        ui(panel::end);
        until(() -> {
            android.view.accessibility.AccessibilityNodeInfo window = automation.getRootInActiveWindow();
            return window != null && Provider.GOOGLE.contentEquals(String.valueOf(window.getPackageName()));
        }, "Google did not come to foreground");
        ui(() -> require(!panel.isVisible(), "handoff overlay not hidden"));
        handoff = "Google app foreground verified";
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int outcome = Activity.RESULT_OK;
        try {
            exercise();
            checkAppHandoff();
            result.putString("stream", "NOVA_SMOKE_PASS · callbacks=" + samples + " · " + handoff);
        } catch (Throwable e) {
            outcome = Activity.RESULT_CANCELED;
            result.putString("stream", "NOVA_SMOKE_FAIL " + Log.getStackTraceString(e));
        } finally {
            runOnMainSync(() -> {
                if (panel != null) panel.destroy();
                if (host != null) host.finish();
            });
            finish(outcome, result);
        }
    }
}
