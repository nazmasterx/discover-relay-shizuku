package dev.novaclient;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;
import android.view.MotionEvent;
import android.view.InputDevice;
import android.graphics.Rect;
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
    private ReleaseProbe release;

    @Override public void onCreate(Bundle options) { super.onCreate(options); start(); }
    @Override public void progress(float p) {
        if (p == 1f) settledOpen = true;
        last = p;
        samples++;
        if (release != null) release.sample(p);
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
        until(check, message, 10000);
    }
    private void until(BooleanSupplier check, String message, long timeoutMillis) {
        long limit = SystemClock.uptimeMillis() + timeoutMillis;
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
        // Allow the emulator compositor to present the overlay on slow hosts.
        SystemClock.sleep(350);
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
    private void pointer(long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(time,SystemClock.uptimeMillis(),action,x,y,0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try { sendPointerSync(event); } finally { event.recycle(); }
    }
    private void practice() {
        // Replay an actual drag on our own visible practice button. A reversal
        // should still reach the activity while the preview is on screen.
        UiAutomation automation = getUiAutomation();
        Rect rect = new Rect();
        until(() -> {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root == null || !host.getPackageName().contentEquals(root.getPackageName())) return false;
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText("Swipe here")) {
                if (n.isVisibleToUser() && n.isClickable()) {
                    n.getBoundsInScreen(rect);
                    return rect.width() > 100 && rect.height() > 15;
                }
            }
            return false;
        }, "practice control not visible");
        ui(() -> require(host.hasWindowFocus(),"settings not visible for practice drag"));
        long t = SystemClock.uptimeMillis();
        float x = rect.left + .08f*rect.width(), y=rect.exactCenterY();
        pointer(t,MotionEvent.ACTION_DOWN,x,y);
        for (int j=1;j<=9;++j) {
            SystemClock.sleep(18);
            pointer(t,MotionEvent.ACTION_MOVE,x+j*rect.width()*.061f,y);
        }
        waitForIdleSync();
        ui(() -> require(((StatusActivity)host).practiceProgress()>.5f, "actual drag dropped"));
        for (int j=8;j>=0;--j) {
            SystemClock.sleep(17);
            pointer(t,MotionEvent.ACTION_MOVE,x+j*rect.width()*.061f,y);
        }
        pointer(t,MotionEvent.ACTION_UP,x,y);
        SystemClock.sleep(420);
        ui(() -> require(((StatusActivity)host).practiceProgress()==0 &&
            Provider.launches==0 && host.hasWindowFocus(), "practice reversal launched Google"));
    }
    private void exercise() throws Exception {
        require("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE),
            "Smoke tests require the disposable Android emulator");
        require(Settings.canDrawOverlays(getTargetContext()), "permission");
        host = startActivitySync(new Intent(getTargetContext(), StatusActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        practice();
        ui(() -> {
            require(Provider.mode(host) == Provider.APP, "fresh install defaults to Google app");
            require(Provider.timing(host) == 1, "fresh install defaults to Standard");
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
    // Observe app-owned state only. No Google frames or content are captured.
    // All writes are on the UI thread. Assertions run on the instrumentation
    // thread so an animation fault still produces a readable test failure.
    private final class ReleaseProbe implements Choreographer.FrameCallback {
        final Handler main = Handler.createAsync(Looper.getMainLooper());
        final Choreographer clock = Choreographer.getInstance();
        final Runnable sampleFrame = this::afterFrame;
        volatile boolean done;
        String error;
        int settleSamples, observedFrames;
        long launchAt, resetAt;
        boolean full, paused;
        float prior = .80f, previousAlpha = 1f;

        void check(boolean condition, String reason) {
            if (!condition && error == null) error = reason;
        }
        void sample(float p) {
            if (done) return;
            if (p == 0f) {
                resetAt = SystemClock.uptimeMillis();
                check(full && Provider.launches == 1 && paused, "premature overlay reset");
                done = true;
                return;
            }
            check(p >= prior && p <= 1f, "release reversed or overshot");
            check(Provider.launches == 0, "Google started before full-width callback");
            check(panel.artworkAlpha() == 1f && panel.windowAlpha() == 1f,
                "opacity changed during settle at " + p);
            prior = p;
            settleSamples++;
            if (p == 1f) full = true;
        }
        @Override public void doFrame(long nanos) {
            // Sample after all callbacks in this frame, regardless of whether
            // the panel or the test got the first Choreographer callback.
            if (!done) main.post(sampleFrame);
        }
        void afterFrame() {
            if (done) return;
            if (Provider.launches > 0 && !paused) {
                launchAt = SystemClock.uptimeMillis();
                check(full && last == 1f, "Google launch preceded full width");
                check(panel.inHandoff() && panel.isVisible(), "no handoff after launch");
                paused = true;
                panel.resumed(false);
                check(panel.inHandoff() && panel.isVisible(), "launcher pause dropped the sheet");
            }
            check(Provider.launches <= 1, "duplicate Google launch");
            if (panel.inHandoff() && paused) {
                float alpha = panel.windowAlpha();
                check(alpha >= 0f && alpha <= previousAlpha, "handoff alpha jumped to " + alpha);
                check(panel.artworkAlpha() == 1f, "artwork faded independently");
                previousAlpha = alpha;
                observedFrames++;
            }
            if (error != null) {
                done = true;
            } else {
                clock.postFrameCallback(this);
            }
        }
        void stop() {
            done = true;
            clock.removeFrameCallback(this);
            main.removeCallbacks(sampleFrame);
        }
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
        final int timing = Build.VERSION.SDK_INT >= 37 ? 1 : 2;
        final int maxMs = timing == 1 ? 240 : 295;
        ui(() -> {
            require(Provider.launches == 0, "earlier test unexpectedly launched Google");
            settledOpen = false;
            Provider.setTiming(getTargetContext(), timing);
            require(Provider.timing(getTargetContext()) == timing, "timing selection ignored");
            require(Reveal.choose(timing, true).deadlineMs <= maxMs, "release deadline exceeded");
            panel = new Panel(getTargetContext(), this);
            require(panel.mount(), "mount for app handoff");
            panel.start();
            panel.move(0.8f, SystemClock.uptimeMillis());
        });
        until(() -> last >= .75f, "handoff gesture");
        SystemClock.sleep(160);
        ui(() -> {
            require(Provider.launches == 0 && !settledOpen, "Google started before release");
            release = new ReleaseProbe();
            release.clock.postFrameCallback(release);
            // Two final velocity samples within a single UI dispatch avoid
            // relying on the emulator's real-time input or frame cadence.
            long when = SystemClock.uptimeMillis();
            panel.move(.84f, when - 18);
            panel.move(.94f, when);
            panel.end(when);
            panel.open(true);
            panel.end();
        });
        until(() -> release.done, "handoff did not finish");
        require(release.error == null, release.error);
        require(release.paused && settledOpen && last == 0f, "missing settle, pause or reset");
        long duration = release.resetAt - release.launchAt;
        // Exact timing is tested offline. The device may miss a frame while a
        // cold activity is created, but it must never leave a stuck window.
        require(duration >= 0 && duration <= maxMs + 1000, "overlay cleanup took " + duration + "ms");
        ui(() -> require(!panel.isVisible() && !panel.inHandoff(), "overlay survived reset"));
        until(() -> foreground(automation, Provider.GOOGLE), "Google did not come to foreground", 22000);
        SystemClock.sleep(450);
        ui(() -> {
            panel.resumed(true);
            require(!panel.isVisible(), "handoff overlay not hidden");
            require(Provider.launches == 1, "duplicate Google start");
        });
        handoff = "Google app foreground verified, one launch after full-width settle"
            + " · " + (timing == 1 ? "Standard" : "Longer")
            + " · opaque settle samples=" + release.settleSamples
            + " · handoff frames observed=" + release.observedFrames
            + " · pause to reset=" + duration + "ms";
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int outcome = Activity.RESULT_OK;
        try {
            exercise();
            checkAppHandoff();
            result.putString("stream", "NOVA_SMOKE_PASS · practice drag verified · callbacks=" + samples + " · " + handoff);
        } catch (Throwable e) {
            outcome = Activity.RESULT_CANCELED;
            result.putString("stream", "NOVA_SMOKE_FAIL " + Log.getStackTraceString(e));
        } finally {
            runOnMainSync(() -> {
                if (release != null) release.stop();
                if (panel != null) panel.destroy();
                if (host != null) host.finish();
            });
            finish(outcome, result);
        }
    }
}
