package dev.novaclient;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Local diagnostics only. The marker is our own view. The private display
 * has no output surface, and the two display policy queries never launch apps.
 */
final class DisplayChecks implements AutoCloseable {
    private static final String GOOGLE = "com.google.android.googlequicksearchbox";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Executor WORKER = Executors.newSingleThreadExecutor();
    private final Activity activity;
    private final FrameLayout slot;
    private final Consumer<Finding> onFinding;
    private final Runnable onFinished;
    private SurfaceView view;
    private SurfaceControlViewHost host;
    private boolean started, drawn, localDone;
    private volatile boolean closed, policyDone;

    DisplayChecks(Activity activity, FrameLayout slot, Consumer<Finding> onFinding, Runnable onFinished) {
        this.activity = activity;
        this.slot = slot;
        this.onFinding = onFinding;
        this.onFinished = onFinished;
    }

    void start() {
        if (started || closed) return;
        started = true;
        MAIN.postDelayed(timeout, 4000);
        schedulePolicy(activity.getApplicationContext(), activity.getComponentName(), new WeakReference<>(this));
        try {
            view = new SurfaceView(activity);
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            view.getHolder().setFormat(PixelFormat.TRANSLUCENT);
            view.getHolder().addCallback(callback);
            slot.addView(view, new FrameLayout.LayoutParams(-1, -1));
        } catch (RuntimeException e) {
            localError(e);
        }
    }

    private final Runnable timeout = () -> {
        if (drawn) localDraw(false);
        else localResult("No frame", "The marker did not draw within four seconds.", Finding.UNKNOWN);
        policyResult(displayIssue("Timed out", "Android did not return a display policy result in time."));
    };

    private final SurfaceHolder.Callback callback = new SurfaceHolder.Callback() {
        @Override public void surfaceCreated(SurfaceHolder holder) { }
        @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            if (width > 0 && height > 0) MAIN.post(() -> attach(holder, width, height));
        }
        @Override public void surfaceDestroyed(SurfaceHolder holder) { }
    };

    @SuppressWarnings("deprecation")
    private void attach(SurfaceHolder holder, int width, int height) {
        if (closed || localDone || host != null || !holder.getSurface().isValid()) return;
        Display display = view.getDisplay();
        if (display == null || !view.isAttachedToWindow()) return;
        try {
            if (Build.VERSION.SDK_INT >= 35 && view.getRootSurfaceControl() != null) {
                host = new SurfaceControlViewHost(activity, display,
                        view.getRootSurfaceControl().getInputTransferToken());
            } else {
                host = new SurfaceControlViewHost(activity, display, view.getHostToken());
            }
            host.setView(new Marker(activity), width, height);
            SurfaceControlViewHost.SurfacePackage child = host.getSurfacePackage();
            if (child == null) {
                localResult("Unavailable", "Android returned no surface for our marker.", Finding.UNKNOWN);
                return;
            }
            try {
                view.setChildSurfacePackage(child); // SurfaceView assumes ownership on success.
            } catch (RuntimeException ex) {
                child.release();
                throw ex;
            }
        } catch (RuntimeException e) {
            localError(e);
        }
    }

    private final class Marker extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Marker(Context context) { super(context); }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (isHardwareAccelerated()) {
                getViewTreeObserver().registerFrameCommitCallback(() -> MAIN.post(() -> {
                    if (drawn) localDraw(true);
                }));
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float edge = Math.min(getWidth(), getHeight());
            canvas.save();
            canvas.scale(edge / 40f, edge / 40f);
            paint.setColor(0xff15836b);
            canvas.drawRoundRect(2, 5, 38, 35, 8, 8, paint);
            paint.setColor(0xffceffed);
            canvas.drawCircle(11, 14, 2.5f, paint);
            canvas.drawRoundRect(9, 23, 29, 26, 1.5f, 1.5f, paint);
            canvas.restore();
            if (!drawn && !isHardwareAccelerated()) MAIN.post(() -> localDraw(false));
            drawn = true;
        }
    }

    private void localDraw(boolean committed) {
        localResult(committed ? "Frame submitted" : "Marker drawn",
                committed ? "Android confirmed a frame from our own embedded view."
                          : "Our marker drew locally. Frame submission was unconfirmed.",
                Finding.NEUTRAL);
    }

    private void localError(RuntimeException error) {
        localResult(error instanceof SecurityException ? "Restricted" : "Unavailable",
                "Android could not host the local marker.", Finding.UNKNOWN);
    }

    private void localResult(String state, String summary, int tone) {
        if (closed || localDone) return;
        localDone = true;
        releaseSurface();
        onFinding.accept(new Finding("Local surface", state, summary,
                "SurfaceControlViewHost tested this app only. A live feed still needs a provider to supply its own surface.", tone));
        finishIfReady();
    }

    private void policyResult(Finding finding) {
        if (closed || policyDone) return;
        policyDone = true;
        onFinding.accept(finding);
        finishIfReady();
    }

    private void finishIfReady() {
        if (!closed && policyDone && localDone) {
            close();
            onFinished.run();
        }
    }

    private void releaseSurface() {
        if (view != null) {
            view.getHolder().removeCallback(callback);
            if (view.getParent() == slot) slot.removeView(view);
            view = null;
        }
        if (host != null) {
            try { host.release(); } catch (RuntimeException ignored) { }
            host = null;
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        MAIN.removeCallbacks(timeout);
        releaseSurface();
    }

    // OEM display services may block. Never retain the Activity across a policy query.
    private static void schedulePolicy(Context app, ComponentName own, WeakReference<DisplayChecks> target) {
        WORKER.execute(() -> {
            if (cancelled(target)) return;
            Finding finding = checkPolicy(app, own);
            MAIN.post(() -> {
                DisplayChecks checks = target.get();
                if (checks != null) checks.policyResult(finding);
            });
        });
    }

    private static boolean cancelled(WeakReference<DisplayChecks> target) {
        DisplayChecks checks = target.get();
        return checks == null || checks.closed || checks.policyDone;
    }

    private static Intent publicGoogleActivity(Context app) {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(GOOGLE);
        ResolveInfo info = app.getPackageManager().resolveActivity(intent, 0);
        ActivityInfo a = info == null ? null : info.activityInfo;
        if (a == null || !GOOGLE.equals(a.packageName) || !a.exported || !a.enabled
                || a.applicationInfo == null || !a.applicationInfo.enabled
                || (a.permission != null && app.checkSelfPermission(a.permission) != PackageManager.PERMISSION_GRANTED)) {
            return null;
        }
        return intent.setClassName(a.packageName, a.name);
    }

    private static String policy(ActivityManager am, Context app, int id, Intent intent) {
        if (intent == null) return "unavailable";
        try {
            return am.isActivityStartAllowedOnDisplay(app, id, intent) ? "allowed" : "blocked";
        } catch (SecurityException e) {
            return "query restricted";
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    private static Finding checkPolicy(Context app, ComponentName own) {
        VirtualDisplay vd = null;
        try {
            DisplayManager dm = app.getSystemService(DisplayManager.class);
            ActivityManager am = app.getSystemService(ActivityManager.class);
            if (dm == null || am == null) return displayIssue("Unavailable", "A display service was unavailable.");
            Intent google = publicGoogleActivity(app);
            Intent self = Intent.makeMainActivity(own);
            // No public or mirroring flags. No surface, media projection or input device.
            vd = dm.createVirtualDisplay("Nova local check", 360, 720, 160, null,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            Display display = vd == null ? null : vd.getDisplay();
            if (display == null || !display.isValid() || (display.getFlags() & Display.FLAG_PRIVATE) == 0) {
                return displayIssue("Unavailable", "No private display was available for the check.");
            }
            int id = display.getDisplayId();
            String control = policy(am, app, id, self);
            String external = policy(am, app, id, google);
            boolean known = external.equals("allowed") || external.equals("blocked");
            String state = known ? (external.equals("allowed") ? "Launch allowed" : "Launch blocked") : "Inconclusive";
            int tone = known ? (external.equals("allowed") ? Finding.NEUTRAL : Finding.WARNING) : Finding.UNKNOWN;
            return new Finding("Private display", state, "Google app " + external + " · Checker " + control,
                    "Android checked launch policy only. No app opened. This cannot confirm a Discover panel or touch support.", tone);
        } catch (SecurityException e) {
            return displayIssue("Restricted", "Android restricted the private display check.");
        } catch (RuntimeException e) {
            return displayIssue("Unavailable", "Android could not complete the private display check.");
        } finally {
            if (vd != null) {
                try { vd.release(); } catch (RuntimeException ignored) { }
            }
        }
    }

    private static Finding displayIssue(String state, String summary) {
        return new Finding("Private display", state, summary,
                "No app opened. This result does not establish whether Google supports embedding.", Finding.UNKNOWN);
    }
}
