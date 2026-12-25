package dev.novaclient;

import android.animation.ValueAnimator;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import android.window.OnBackInvokedDispatcher;
import android.window.OnBackInvokedCallback;

import static android.view.WindowManager.LayoutParams.*;

/** A user-approved overlay. All methods run on the UI thread. No application token is reused. */
final class Panel implements Choreographer.FrameCallback {
    interface Listener {
        void progress(float p);
        void unavailable();
    }
    private final Context context;
    private final Listener listener;
    private final WindowManager wm;
    private final WindowManager.LayoutParams params;
    private final Root root;
    private final LinearLayout sheet;
    private final Handler handler = new Handler(Looper.getMainLooper());
    // Keep normal event ordering for the gesture and its cancellation. Once
    // Google has launched, a pending traversal must not hold up our cleanup.
    private final Handler revealHandler = Handler.createAsync(Looper.getMainLooper());
    private final Choreographer clock = Choreographer.getInstance();
    private final Motion motion = new Motion();
    private final int baseFlags = FLAG_LAYOUT_IN_SCREEN | FLAG_HARDWARE_ACCELERATED;
    // Like a temporary drawer, the visible preview dismisses on any fresh
    // press and does not let taps pass through to another app. Nova keeps
    // the pointer that started its drag. The hidden root has visibility GONE.
    private final int inactive = FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL;
    private final Runnable idle = this::discardWeb;
    private final Runnable abort = this::checkIdle;
    private final Runnable releaseWindow = this::hide;
    private final android.graphics.drawable.ColorDrawable scrim =
        new android.graphics.drawable.ColorDrawable(0xff000000);
    private long lastSample, blockAutoOpenUntil;
    private float initialSlope;
    private boolean launching, handedOff;
    private Runnable frameCommit;
    private long revealStart;
    private Reveal revealTiming;
    private final Runnable beginFade = this::post;
    private SwipePreview preview;
    private final int ink, surface, accent, dim;
    private WebPanel web;
    private boolean mounted, scheduled, moving, dragging, interactive, eligible = true;
    private int mode = -1;
    private float shown, pending, from, goal;
    private long since, length, previous;
    private int budget;
    private final Runnable warm = () -> {
        if (mounted && eligible && web != null && allowed()) {
            web.activate();
            handler.postDelayed(idle, 180000);
        }
    };

    Panel(Context base, Listener listener) {
        this.listener = listener;
        Display display = base.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        Context win = base.createDisplayContext(display).createWindowContext(TYPE_APPLICATION_OVERLAY, null);
        boolean dark = (win.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
        context = new ContextThemeWrapper(win, dark ? android.R.style.Theme_Material_NoActionBar
            : android.R.style.Theme_Material_Light_NoActionBar);
        wm = context.getSystemService(WindowManager.class);
        surface = dark ? 0xff101b2b : 0xfff5f8fb;
        ink = dark ? 0xfff1f6fc : 0xff11253c;
        accent = dark ? 0xff93edd1 : 0xff006555;
        dim = dark ? 0xffb0c2d8 : 0xff405a70;
        params = new WindowManager.LayoutParams(MATCH_PARENT, MATCH_PARENT, TYPE_APPLICATION_OVERLAY,
            baseFlags | inactive, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.setTitle("Nova Panel");
        params.setFitInsetsTypes(0);
        params.windowAnimations = 0;
        root = new Root(context);
        root.setVisibility(View.GONE);
        scrim.setAlpha(0);
        root.setBackground(scrim);
        sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                int r = Math.min(dp(26),Math.round((1f-shown)*v.getWidth()*.82f));
                outline.setRoundRect(-r,0,v.getWidth(),v.getHeight(),r);
            }
        });
        sheet.setBackgroundColor(surface);
        sheet.setOnApplyWindowInsetsListener((v, w) -> {
            Insets in = w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(in.left, in.top, in.right, in.bottom);
            return w;
        });
        root.addView(sheet, MATCH_PARENT, MATCH_PARENT);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> sheet.setTranslationX((shown - 1f) * (r-l)));
        budget = Math.round(1_000_000_000f / Math.max(30f, display.getRefreshRate()));
    }

    boolean mount() {
        if (!Settings.canDrawOverlays(context)) return false;
        if (mounted) return true;
        try {
            wm.addView(root, params);
            mounted = true;
            configure();
            return true;
        } catch (RuntimeException e) {
            destroy();
            return false;
        }
    }

    private boolean allowed() {
        return eligible && Settings.canDrawOverlays(context) &&
            context.getSystemService(PowerManager.class).isInteractive() &&
            !context.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private int dp(float v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }
    private TextView label(String text, int size, int color) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(12), dp(6), dp(12), dp(6));
        return v;
    }
    private Button action(String title, Runnable run) {
        Button b = new Button(context, null, android.R.attr.borderlessButtonStyle);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setMinWidth(dp(48));
        b.setMinimumWidth(dp(48));
        b.setTextColor(accent);
        b.setOnClickListener(v -> run.run());
        return b;
    }

    private void configure() {
        int next = Provider.mode(context);
        if (next == mode && (next == Provider.APP || web != null)) return;
        handler.removeCallbacks(warm);
        handler.removeCallbacks(idle);
        discardWeb();
        mode = next;
        sheet.removeAllViews();
        sheet.setClipToOutline(mode == Provider.APP);
        preview = null;
        if (mode == Provider.APP) {
            boolean night = (context.getResources().getConfiguration().uiMode &
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            sheet.setBackgroundColor(SwipePreview.paper(night));
            preview = new SwipePreview(context,night);
            sheet.addView(preview,MATCH_PARENT,MATCH_PARENT);
            return;
        }
        sheet.setBackgroundColor(surface);
        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        Button dismiss = action("×", this::close);
        dismiss.setTextSize(24);
        dismiss.setContentDescription("Close panel");
        bar.addView(dismiss);
        TextView title = label(mode == Provider.WEB ? "google.com" : "UK news", 16, ink);
        title.setSingleLine(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        sheet.addView(bar, MATCH_PARENT, WRAP_CONTENT);
        bar.addView(action("Refresh", () -> { if (web != null) web.reload(); }));
        bar.addView(action("Google app", this::openGoogle));
        web = new WebPanel(context, mode == Provider.NEWS, uri -> {
            if (interactive && allowed() && Provider.article(context, uri)) hide();
        });
        sheet.addView(web, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        if (eligible) handler.postDelayed(warm, 400);
    }

    void configurationChanged() {
        hide();
        if (mode == Provider.APP) mode = -1;
    }

    private void openGoogle() {
        if (allowed() && Provider.google(context)) hide();
    }

    private void discardWeb() {
        if (web == null || dragging || moving || interactive) return;
        sheet.removeView(web);
        web.dispose();
        web = null;
    }

    private boolean reveal() {
        if (!mounted || handedOff || !allowed()) return false;
        configure();
        handler.removeCallbacks(idle);
        handler.removeCallbacks(warm);
        handler.removeCallbacks(abort);
        root.setVisibility(View.VISIBLE);
        if (Build.VERSION.SDK_INT >= 35)
            sheet.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);
        if (web != null) web.activate();
        previous = 0;
        return true;
    }
    void resumed(boolean active) {
        boolean returning = !eligible;
        eligible = active;
        // Launcher pause commonly arrives before Google has drawn. Only a
        // successful launch gets to finish the short, bounded visual transition.
        if (handedOff) {
            if (active && returning) hide();
            return;
        }
        if (!active) hide();
        else if (mounted && !dragging && !interactive && !moving && !launching) configure();
    }

    void start() { start(SystemClock.uptimeMillis()); }
    void start(long when) {
        if (handedOff || !reveal()) return;
        cancelCommit();
        launching = false;
        dragging = true;
        moving = false;
        lastSample = when;
        motion.begin(false, when);
        if (shown != 0f) motion.move(shown, when);
        pending = shown;
        handler.postDelayed(abort, 8000);
    }

    private void checkIdle() {
        if (!dragging) return;
        long left = lastSample + 8000 - SystemClock.uptimeMillis();
        if (left > 0) handler.postDelayed(abort,left);
        else hide();
    }

    void move(float value, long millis) {
        if (!dragging) return;
        lastSample = millis;
        pending = motion.move(value, millis);
        post();
    }
    void end() { end(SystemClock.uptimeMillis()); }
    void end(long when) {
        if (!dragging) return;
        boolean commit = motion.finish(when, false);
        settle(commit, true, commit);
    }
    void open(boolean animate) {
        if (launching || handedOff || SystemClock.uptimeMillis() < blockAutoOpenUntil) return;
        if (reveal()) settle(true, animate, true);
    }
    void close() { close(true); }
    void close(boolean animate) {
        if (!isVisible()) return;
        if (handedOff) return; // Already closing. New presses and detach still hide immediately.
        settle(false, animate, false);
    }

    private void settle(boolean open, boolean animate, boolean launch) {
        handler.removeCallbacks(abort);
        boolean fromDrag = dragging;
        if (dragging) apply(pending);
        dragging = false;
        moving = false;
        cancelCommit();
        launching = open && launch && mode == Provider.APP;
        from = shown;
        goal = open ? 1f : 0f;
        int millis = mode == Provider.APP ? motion.settleMillis(goal-from,fromDrag)
                                        : Motion.duration(goal-from);
        initialSlope = mode == Provider.APP ? motion.slope(goal-from,millis,fromDrag) : 3f;
        length = animate && ValueAnimator.areAnimatorsEnabled() ? millis * 1000000L : 0L;
        if (length == 0) { finish(); return; }
        since = 0;
        moving = true;
        post();
    }

    private void cancelCommit() {
        Runnable old = frameCommit;
        frameCommit = null;
        if (old == null) return;
        handler.removeCallbacks(old);
        root.removeCallbacks(old);
        ViewTreeObserver observer=root.getViewTreeObserver();
        if (observer.isAlive()) observer.unregisterFrameCommitCallback(old);
    }

    private void awaitFullFrame() {
        // The callback is for our own surface. It says nothing about the first
        // frame in the Google app. A stale callback must never open a new session.
        Runnable committed = new Runnable() {
            @Override public void run() {
                if (Looper.myLooper()!=Looper.getMainLooper()) {
                    handler.post(this);
                    return;
                }
                if (frameCommit != this) return;
                cancelCommit();
                handoff();
            }
        };
        frameCommit = committed;
        ViewTreeObserver observer=root.getViewTreeObserver();
        if (root.isHardwareAccelerated() && observer.isAlive()) {
            observer.registerFrameCommitCallback(committed);
            root.invalidate();
        } else {
            root.postOnAnimation(committed);
        }
        // Some OEMs can suppress a commit if a held slide is already at 100%.
        // Never leave an unresponsive panel waiting for it.
        handler.postDelayed(committed, 96);
    }

    private void handoff() {
        if (!launching || !isVisible() || mode != Provider.APP || !allowed()) {
            hide();
            return;
        }
        launching = false;
        revealTiming = Reveal.choose(Provider.timing(context), ValueAnimator.areAnimatorsEnabled());
        if (!Provider.google(context)) { hide(); return; }
        handedOff = true;
        revealStart = System.nanoTime();
        blockAutoOpenUntil = SystemClock.uptimeMillis() + 500;
        // The full-width sheet completely covers the scrim. Remove that layer
        // now so that fading the sheet cannot introduce an extra dark frame.
        scrim.setAlpha(0);
        if (revealTiming.fadeMs == 0) {
            revealHandler.postDelayed(releaseWindow,revealTiming.holdMs);
        } else {
            revealHandler.postDelayed(beginFade,revealTiming.holdMs);
            revealHandler.postDelayed(releaseWindow,revealTiming.deadlineMs);
        }
    }

    private void fade(long nanos) {
        float opacity = revealTiming.opacity(nanos - revealStart);
        if (opacity <= 0f) { hide(); return; }
        sheet.setAlpha(opacity);
        post();
    }

    boolean inHandoff() { return handedOff; }
    float windowAlpha() { return sheet.getAlpha(); }
    float artworkAlpha() { return preview==null ? 1f : preview.getAlpha(); }

    private void post() {
        if (!scheduled) {
            scheduled = true;
            clock.postFrameCallback(this);
        }
    }

    @Override public void doFrame(long nanos) {
        scheduled = false;
        if (!mounted) return;
        if (handedOff) { fade(nanos); return; }
        if (!eligible) return;
        if (!moving && !dragging) return;
        if (previous != 0) {
            Provider.frames++;
            if (nanos - previous > budget * 1.5f) Provider.late++;
        }
        previous = nanos;
        if (dragging) { apply(pending); return; }
        if (since == 0) since = nanos;
        float elapsed = (float)(nanos - since) / length;
        if (elapsed >= 1f) { finish(); return; }
        apply(from + (goal - from) * Motion.advance(elapsed,initialSlope));
        post();
    }

    private void apply(float p) {
        if (shown == p) return;
        float old = shown;
        shown = p;
        if (preview != null) {
            scrim.setAlpha((int)(74*p));
            if (old > .85f || p > .85f) sheet.invalidateOutline();
        }
        sheet.setTranslationX((p - 1f) * Math.max(1,root.getWidth()));
        listener.progress(p);
    }

    private void finish() {
        moving = false;
        if (goal == 0f) { hide(); return; }
        apply(1f);
        if (launching) {
            awaitFullFrame();
            return;
        }
        if (mode == Provider.APP) { hide(); return; }
        if (Build.VERSION.SDK_INT >= 35) sheet.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
        touch(true);
    }

    private void touch(boolean enable) {
        if (enable == interactive || !mounted) return;
        interactive = enable;
        params.flags = baseFlags | (enable ? 0 : inactive);
        try { wm.updateViewLayout(root, params); }
        catch (RuntimeException e) {
            mounted = false;
            try { wm.removeViewImmediate(root); } catch (RuntimeException ignored) {}
            listener.unavailable();
        }
    }

    void hide() {
        cancelCommit();
        revealHandler.removeCallbacks(beginFade);
        revealHandler.removeCallbacks(releaseWindow);
        launching = handedOff = false;
        scrim.setAlpha(0);
        handler.removeCallbacks(abort);
        handler.removeCallbacks(warm);
        handler.removeCallbacks(idle);
        moving = dragging = scheduled = false;
        clock.removeFrameCallback(this);
        root.setVisibility(View.GONE);
        sheet.setAlpha(1f);
        if (Build.VERSION.SDK_INT >= 35) sheet.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
        touch(false);
        if (web != null) { web.sleep(); handler.postDelayed(idle, 180000); }
        apply(0f);
    }
    void trim() { if (!interactive && !moving && !dragging) discardWeb(); }
    void destroy() {
        hide();
        handler.removeCallbacksAndMessages(null);
        discardWeb();
        if (mounted) {
            mounted = false;
            try { wm.removeViewImmediate(root); } catch (RuntimeException ignored) {}
        }
    }
    boolean isVisible() { return mounted && root.getVisibility() == View.VISIBLE; }

    private final class Root extends FrameLayout {
        final int threshold;
        float x, y;
        boolean vertical, closing;
        private OnBackInvokedCallback backAction;
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (Build.VERSION.SDK_INT >= 33) {
                OnBackInvokedDispatcher dispatcher = findOnBackInvokedDispatcher();
                if (dispatcher != null) {
                    backAction = Panel.this::close;
                    dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backAction);
                }
            }
        }
        @Override protected void onDetachedFromWindow() {
            if (Build.VERSION.SDK_INT >= 33 && backAction != null) {
                OnBackInvokedDispatcher dispatcher = findOnBackInvokedDispatcher();
                if (dispatcher != null) dispatcher.unregisterOnBackInvokedCallback(backAction);
                backAction = null;
            }
            super.onDetachedFromWindow();
        }
        Root(Context c) {
            super(c);
            threshold = ViewConfiguration.get(c).getScaledTouchSlop();
            setFocusableInTouchMode(true);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (mode == Provider.APP || !interactive) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) hide();
                return true;
            }
            return super.dispatchTouchEvent(event);
        }
        @Override public boolean dispatchKeyEvent(KeyEvent key) {
            if (key.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(key);
            if (key.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (!interactive || moving) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                x=e.getX(); y=e.getY();
                closing = vertical = false;
                return false;
            }
            if (e.getPointerCount() > 1) vertical = true;
            if (e.getActionMasked() != MotionEvent.ACTION_MOVE || vertical) return false;
            float dx=x-e.getX(), dy=Math.abs(e.getY()-y);
            if (dy > threshold && dy >= dx) vertical = true;
            if (dx > threshold && dx > dy * 1.5f && !vertical) {
                closing = dragging = true;
                if (Build.VERSION.SDK_INT >= 35)
                    sheet.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);
                lastSample = e.getDownTime();
                motion.begin(true, lastSample);
                previous = 0;
                pending = 1f;
                move(1f - dx / Math.max(1, getWidth()), e.getEventTime());
                handler.postDelayed(abort, 8000);
                return true;
            }
            return false;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            // Empty space has no child consuming DOWN, so interception stops after it.
            if (!closing && e.getActionMasked() == MotionEvent.ACTION_MOVE) onInterceptTouchEvent(e);
            if (!closing) return true;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)
                move(1f + (e.getX()-x) / Math.max(1, getWidth()), e.getEventTime());
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                closing = false;
                settle(motion.finish(e.getEventTime(), action == MotionEvent.ACTION_CANCEL), true, false);
            }
            return true;
        }
    }
}
