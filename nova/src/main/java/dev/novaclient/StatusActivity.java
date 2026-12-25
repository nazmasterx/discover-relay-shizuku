package dev.novaclient;

import android.app.Activity;
import android.os.RemoteException;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.libraries.launcherclient.ILauncherOverlay;

/** User-initiated connection check. No feed content or account information is read. */
public class StatusActivity extends Activity {
    private NativeLink link;
    private ILauncherOverlay panel;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean separate, previewing;
    private TextView detail, novaInfo;
    private final Runnable noStatus = () -> finishCheck(false, "No panel response");
    private final Runnable noScroll = () -> finishCheck(false, "No movement reported");
    private int generation;
    private Button run;
    private TextView result, version, widgets;
    private View dot;
    private boolean dark, success;
    private String lastResult;
    private int ink, muted, accent, card;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private LinearLayout column(int padding) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        return layout;
    }

    private TextView text(LinearLayout parent, String label, int size, int colour,
                          boolean medium, int top) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(size);
        t.setTextColor(colour);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setLineSpacing(0, 1.08f);
        t.setPadding(0, dp(top), 0, 0);
        parent.addView(t);
        return t;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        separate = "dev.novaclient.check".equals(getPackageName());
        dark = (getResources().getConfiguration().uiMode &
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xffedf8fc : 0xff0b2432;
        muted = dark ? 0xffacc3cf : 0xff475d6b;
        accent = dark ? 0xff86ebc8 : 0xff00664f;
        card = dark ? 0xff142e3d : 0xffffffff;

        getWindow().setDecorFitsSystemWindows(false);
        ScrollView screen = new ScrollView(this);
        screen.setBackgroundColor(dark ? 0xff091b27 : 0xffedf5f4);
        screen.setVerticalScrollBarEnabled(false);
        screen.setOnApplyWindowInsetsListener((v, windowInsets) -> {
            Insets i = windowInsets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return windowInsets;
        });
        LinearLayout body = column(22);
        screen.addView(body, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        screen.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int margin = Math.max(0, (r - l - v.getPaddingLeft() - v.getPaddingRight() - dp(580)) / 2);
            int p = margin + dp(22);
            if (body.getPaddingLeft() != p) body.setPadding(p, dp(22), p, dp(22));
        });

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(header);
        LinearLayout title = column(0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        text(title, separate ? "NOVA CHECK" : "NOVA COMPANION", 12, accent, true, 0)
                .setLetterSpacing(0.14f);
        text(title, "Discover", 34, ink, true, 2).setAccessibilityHeading(true);
        header.addView(new StackMark(this), dp(76), dp(76));

        TextView intro = text(body, separate
                ? "Keep your current companion installed. Test whether Google will attach a live Discover panel to this screen."
                : "In Nova Settings, open Feed page and select Google. Swipe right from the first home screen to try the panel.",
                16, muted, false, 12);
        intro.setPadding(0, dp(12), 0, dp(22));

        LinearLayout check = column(20);
        check.setBackground(shape(card, 24));
        body.addView(check);
        text(check, "Native connection", 15, muted, true, 0).setAccessibilityHeading(true);
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(8), 0, dp(10));
        check.addView(line);
        dot = new View(this);
        line.addView(dot, dp(10), dp(10));
        result = text(line, "", 21, ink, true, 0);
        result.setPaddingRelative(dp(12), 0, 0, 0);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        detail = text(check, "",
                15, muted, false, 0);
        run = new Button(this, null, 0);
        run.setText("Run check");
        run.setTextSize(17);
        run.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        run.setTextColor(dark ? 0xff062c24 : 0xffffffff);
        run.setAllCaps(false);
        run.setGravity(Gravity.CENTER);
        run.setMinHeight(dp(52));
        run.setPadding(dp(16), dp(12), dp(16), dp(12));
        run.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000),
                shape(accent, 18), null));
        run.setOnClickListener(v -> {
            if (success && panel != null) preview();
            else test();
        });
        LinearLayout.LayoutParams buttonLayout = new LinearLayout.LayoutParams(-1, -2);
        buttonLayout.topMargin = dp(18);
        check.addView(run, buttonLayout);

        text(body, "On this device", 21, ink, true, 28).setAccessibilityHeading(true);
        if (!separate) {
            text(body, "Nova session", 14, muted, true, 12);
            novaInfo = text(body, "", 16, ink, false, 3);
        }
        text(body, "Google app version", 14, muted, true, 12);
        version = text(body, "", 16, ink, false, 3);
        text(body, "Google home screen widgets", 14, muted, true, 16);
        widgets = text(body, "", 16, ink, false, 3);
        if (state != null) {
            lastResult = state.getString("result");
            success = state.getBoolean("success");
            if (success && separate) lastResult = "Previously attached";
        }
        render();
        setContentView(screen);
        int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) controller.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
    }

    private void render() {
        boolean ready = success && panel != null;
        boolean busy = link != null && !ready;
        result.setText(busy ? (panel == null ? "Connecting…" : "Waiting for panel…")
                : lastResult == null ? "Ready to check" : lastResult);
        String hint = separate ? "Only Google can supply the cards. No Google app shortcut is used."
                : "This checks the service only. Swipe in Nova to test the feed.";
        if (ready) hint = "Google accepted the window. Preview the panel to see whether stories load.";
        else if (!busy && lastResult != null && !success) {
            if (lastResult.startsWith("Google declined") || lastResult.contains("denied"))
                hint = "Access was refused. Keep your current setup. No permissions are needed here.";
            else if (lastResult.startsWith("No panel") || lastResult.startsWith("Panel unavailable"))
                hint = "The service answered, but it did not enable the panel. Keep your current setup.";
            else hint = "The check could not confirm access. Keep your current setup.";
        }
        detail.setText(hint);
        int colour = busy || lastResult == null ? muted : success ? accent
                : dark ? 0xffffb58e : 0xffa64819;
        dot.setBackground(shape(colour, 5));
        run.setText(ready ? "Preview Discover" : lastResult == null ? "Run check" : "Check again");
        run.setEnabled(!busy);
        run.setAlpha(busy ? 0.64f : 1f);
    }

    void test() {
        if (link != null || isFinishing() || isDestroyed()) return;
        if (!separate && Provider.novaActive) {
            finishCheck(true, "Nova session active");
            return;
        }
        success = false;
        int attempt = ++generation;
        link = new NativeLink(this, new NativeLink.Listener() {
            @Override public void connected(ILauncherOverlay overlay) {
                if (attempt != generation) return;
                if (separate) attachOwnWindow(overlay, attempt);
                else finishCheck(true, "Native service connected");
            }

            @Override public void ended(String message) {
                if (attempt == generation) finishCheck(false, message);
            }
        });
        render();
        link.start();
    }

    private void attachOwnWindow(ILauncherOverlay overlay, int attempt) {
        View decor = getWindow().getDecorView();
        if (!decor.isAttachedToWindow() || !(decor.getLayoutParams() instanceof WindowManager.LayoutParams)) {
            finishCheck(false, "Test window unavailable");
            return;
        }
        WindowManager.LayoutParams params = (WindowManager.LayoutParams) decor.getLayoutParams();
        int googleUid = Provider.uid(this, Provider.GOOGLE);
        int api = link.apiVersion();
        Log.i("NovaNative", "Service connected, overlay API " + api);
        panel = overlay;
        render();
        main.postDelayed(noStatus, 7500);
        ILauncherOverlayCallback callback = new ILauncherOverlayCallback.Stub() {
            @Override public void overlayStatusChanged(int status) {
                if (Binder.getCallingUid() != googleUid) return;
                main.post(() -> {
                    if (attempt != generation || panel == null) return;
                    Log.i("NovaNative", "Panel status " + status);
                    if ((status & 1) != 0) {
                        if (!success) finishCheck(true, "Native panel attached");
                    } else if (success) finishCheck(false, "Panel unavailable");
                    // Zero can be transient during initialisation. Keep the original deadline.
                });
            }
            @Override public void overlayScrollChanged(float progress) {
                if (Binder.getCallingUid() != googleUid || !Float.isFinite(progress)) return;
                main.post(() -> {
                    if (attempt != generation || !previewing || progress <= 0) return;
                    previewing = false;
                    main.removeCallbacks(noScroll);
                    Log.i("NovaNative", "Panel moved");
                });
            }
        };
        try {
            if (api >= 3) {
                Bundle data = new Bundle();
                data.putParcelable("layout_params", params);
                data.putParcelable("configuration", getResources().getConfiguration());
                data.putInt("client_options", 15);
                overlay.windowAttached2(data, callback);
            } else overlay.windowAttached(params, callback, 15);
            if (api >= 4) overlay.setActivityState(3);
            else overlay.onResume();
        } catch (RemoteException | RuntimeException e) {
            finishCheck(false, "Window request failed");
        }
    }

    private void preview() {
        if (previewing || panel == null) return;
        try {
            previewing = true;
            main.postDelayed(noScroll, 4500);
            panel.openOverlay(1);
        } catch (RemoteException | RuntimeException e) {
            finishCheck(false, "Preview unavailable");
        }
    }

    private void finishCheck(boolean ok, String message) {
        main.removeCallbacks(noStatus);
        lastResult = message;
        success = ok;
        if (!ok || panel == null) stopCheck();
        else render();
        Log.i("NovaNative", "RESULT: " + message);
    }

    private void stopCheck() {
        generation++;
        main.removeCallbacks(noStatus);
        main.removeCallbacks(noScroll);
        previewing = false;
        if (panel != null) {
            try {
                if (link.apiVersion() >= 4) panel.setActivityState(0);
                else panel.onPause();
                panel.windowDetached(isChangingConfigurations());
            } catch (RemoteException | RuntimeException ignored) { }
            panel = null;
            if (success) lastResult = "Previously attached";
        }
        NativeLink current = link;
        link = null;
        if (current != null) current.close();
        render();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("result", lastResult);
        state.putBoolean("success", success);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        if (novaInfo != null) novaInfo.setText(Provider.status + "  ·  " + Provider.swipes + " swipes");
        version.setText(Provider.version(this));
        widgets.setText(Provider.widgetNames(this));
    }

    @Override protected void onPause() {
        stopCheck();
        super.onPause();
    }

    /** Decorative cards only. The diagnostic screen never draws a sample feed. */
    private final class StackMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        StackMark(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas c) {
            c.save();
            c.scale(getWidth() / 76f, getHeight() / 76f);
            for (int i = 0; i < 3; i++) {
                c.save();
                c.rotate(-16 + 13 * i, 38, 40);
                paint.setColor(i == 0 ? (dark ? 0xff344e68 : 0xff98b6cb)
                        : i == 1 ? (dark ? 0xff399b8d : 0xff63c5a8) : accent);
                float y = 27 - i * 7;
                c.drawRoundRect(13, y, 63, y + 36, 8, 8, paint);
                if (i == 2) {
                    paint.setColor(dark ? 0xff123943 : 0xffebfcf7);
                    c.drawCircle(25, y + 12, 3, paint);
                    c.drawRoundRect(22, y + 22, 48, y + 25, 1.5f, 1.5f, paint);
                }
                c.restore();
            }
            c.restore();
        }
    }
}
