package dev.novaclient;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
    private volatile boolean settledOpen;

    @Override public void onCreate(Bundle options) { super.onCreate(options); start(); }
    @Override public void progress(float p) {
        if (p == 1f) settledOpen = true;
        last = p;
        samples++;
    }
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
        long limit = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < limit && !unavailable) {
            if (check.getAsBoolean()) return;
            SystemClock.sleep(30);
        }
        throw new AssertionError(message);
    }
    private boolean foreground(UiAutomation automation, String pkg) {
        AccessibilityNodeInfo node = automation.getRootInActiveWindow();
        return node != null && pkg.equals(String.valueOf(node.getPackageName()));
    }
    private void saveSwipe() throws Exception {
        // This test-only capture must be confined to a disposable emulator and our
        // own local UI. It happens before either web mode or the Google handoff.
        UiAutomation automation = getUiAutomation();
        String pkg = host.getPackageName();
        until(() -> foreground(automation, pkg), "settings not foreground");
        CountDownLatch drawn = new CountDownLatch(1);
        ui(() -> {
            require(panel.isVisible() && host.hasWindowFocus(), "settings under swipe");
            View decor = host.getWindow().getDecorView();
            decor.postOnAnimation(() -> decor.postOnAnimation(drawn::countDown));
        });
        require(drawn.await(3, TimeUnit.SECONDS), "swipe frame timeout");
        require(foreground(automation, pkg), "settings lost focus before capture");
        Bitmap screenshot = automation.takeScreenshot();
        require(screenshot != null, "emulator screenshot");
        try {
            require(foreground(automation, pkg), "settings lost focus during capture");
            ui(() -> {
                require(Provider.mode(host) == Provider.APP && Provider.launches == 0,
                    "capture must precede any handoff");
                require(host.hasWindowFocus() && panel.isVisible() && Math.abs(last - .76f) < .001f,
                    "swipe moved before capture");
            });
            try (FileOutputStream out = new FileOutputStream(new File(host.getFilesDir(), "swipe.png"))) {
                require(screenshot.compress(Bitmap.CompressFormat.PNG, 100, out), "PNG encoding");
            }
        } finally {
            screenshot.recycle();
        }
    }
    private void checkAbort() throws Exception {
        ui(() -> {
            panel.start();
            panel.move(.76f, SystemClock.uptimeMillis());
        });
        until(() -> Math.abs(last - .76f) < .001f, "swipe should track the finger");
        saveSwipe();
        ui(() -> {
            panel.move(.08f, SystemClock.uptimeMillis());
            panel.end();
        });
        until(() -> last == 0, "reversed swipe remains on home screen");
        for (boolean pause : new boolean[]{false, true}) {
            ui(() -> {
                require(!panel.isVisible() && Provider.launches == 0, "unintended start");
                panel.start();
                panel.move(.72f, SystemClock.uptimeMillis());
            });
            until(() -> last >= .7f, "drag before interruption");
            ui(() -> {
                // Stop the release before the next animation frame. An old commit
                // must not fire even when eligibility returns immediately.
                panel.end();
                if (pause) {
                    panel.resumed(false);
                    require(!panel.isVisible(), "pause failed to abort");
                    panel.resumed(true);
                } else panel.close();
                panel.end();
            });
            until(() -> last == 0f, "abort failed to reset progress");
            // Outlast the longest settle to catch delayed launch callbacks.
            SystemClock.sleep(450);
            ui(() -> {
                require(!panel.isVisible(), "stale window after abort");
                require(Provider.launches == 0 && host.hasWindowFocus(), "late Google launch");
            });
        }
    }
    private void exercise() throws Exception {
        require("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE),
            "Smoke tests require the disposable Android emulator");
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
        checkAbort();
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
        UiAutomation automation = getUiAutomation();
        require(automation.performGlobalAction(
            android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME), "return home");
        until(() -> !host.hasWindowFocus(), "settings still visible");
        SystemClock.sleep(800);
        ui(() -> {
            require(Provider.launches == 0, "earlier test unexpectedly launched Google");
            settledOpen = false;
            panel = new Panel(getTargetContext(), this);
            require(panel.mount(), "mount for app handoff");
            panel.start();
            panel.move(0.8f, SystemClock.uptimeMillis());
        });
        until(() -> last >= .75f, "handoff gesture");
        SystemClock.sleep(160);
        ui(() -> {
            require(Provider.launches == 0 && !settledOpen, "Google started before release");
            panel.end();
            panel.open(true);
            panel.end();
        });
        until(() -> settledOpen && last == 0f, "handoff should reach full width and reset");
        until(() -> foreground(automation, Provider.GOOGLE), "Google did not come to foreground");
        SystemClock.sleep(450);
        ui(() -> {
            require(!panel.isVisible(), "handoff overlay not hidden");
            require(Provider.launches == 1, "duplicate Google start");
        });
        handoff = "Google app foreground verified, one launch after full-width settle";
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
