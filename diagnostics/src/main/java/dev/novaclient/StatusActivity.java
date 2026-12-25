package dev.novaclient;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.util.Log;
import android.view.*;
import android.widget.*;
import android.widget.LinearLayout.LayoutParams;

/** Local diagnostic with no background work after leaving this activity. */
public final class StatusActivity extends Activity implements CheckRun.Sink {
    private ScrollView screen;
    private LinearLayout results;
    private FrameLayout marker;
    private TextView eyebrow, headline, subtitle, software, foot;
    private Button primary, rerun, preview;
    private ProgressBar progress;
    private CheckRun current;
    private Finding[] findings;
    private String versions;
    private boolean interrupted;
    private int ink, quiet, teal, warm, card, border, background, tint, buttonInk;
    private static final int WRAP = LayoutParams.WRAP_CONTENT, WIDE = LayoutParams.MATCH_PARENT;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        return d;
    }
    private LayoutParams margin(int top) {
        LayoutParams lp = new LayoutParams(WIDE, WRAP);
        lp.topMargin = dp(top);
        return lp;
    }
    private LinearLayout col(int padding) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(padding),dp(padding),dp(padding),dp(padding));
        return l;
    }
    private TextView text(LinearLayout parent, String msg, int size, int color, boolean medium, int gap) {
        TextView t = new TextView(this);
        t.setText(msg);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setLineSpacing(0, 1.06f);
        parent.addView(t, margin(gap));
        return t;
    }
    private Button action(LinearLayout parent, String msg, boolean solid, int gap, Runnable handler) {
        Button b = new Button(this, null, 0);
        b.setAllCaps(false);
        b.setText(msg);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(16);
        b.setTextColor(solid ? buttonInk : teal);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setPadding(dp(12),dp(10),dp(12),dp(10));
        b.setMinHeight(dp(solid ? 50 : 46));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30229a82),
                shape(solid ? teal : tint, 16), null));
        b.setOnClickListener(v -> handler.run());
        parent.addView(b, margin(gap));
        return b;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xffeffbff : 0xff0d2937;
        quiet = dark ? 0xffb3cbd3 : 0xff475e6a;
        background = dark ? 0xff091b25 : 0xffedf5f4;
        card = dark ? 0xff132d3b : 0xffffffff;
        teal = dark ? 0xff85e9c8 : 0xff006751;
        warm = dark ? 0xffffb788 : 0xff96431c;
        tint = dark ? 0xff204451 : 0xffe1f3ed;
        border = dark ? 0xff284353 : 0xffdeebea;
        buttonInk = dark ? 0xff073429 : 0xffffffff;
        getWindow().setDecorFitsSystemWindows(false);
        screen = new ScrollView(this);
        screen.setBackgroundColor(background);
        screen.setVerticalScrollBarEnabled(false);
        screen.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets edge = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(edge.left, edge.top, edge.right, edge.bottom);
            return insets;
        });
        LinearLayout body = col(20);
        screen.addView(body, new FrameLayout.LayoutParams(WIDE, WRAP, Gravity.CENTER_HORIZONTAL));
        screen.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            int p = dp(20) + Math.max(0,(r-l-v.getPaddingLeft()-v.getPaddingRight()-dp(584))/2);
            if (body.getPaddingLeft()!=p) body.setPadding(p,dp(20),p,dp(20));
        });
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(top, margin(0));
        LinearLayout name = col(0);
        top.addView(name, new LayoutParams(0,WRAP,1));
        text(name,"NOVA CHECK   /   0.5",12,teal,true,0).setLetterSpacing(.13f);
        text(name,"Discover",34,ink,true,1).setAccessibilityHeading(true);
        FrameLayout logo = new FrameLayout(this);
        top.addView(logo, dp(74), dp(74));
        logo.addView(new StackMark(this),dp(74),dp(74));
        marker = new FrameLayout(this);
        logo.addView(marker,new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER));
        text(body,Provider.device(),14,quiet,false,9);
        LinearLayout hero = col(19);
        hero.setBackground(shape(card,23));
        body.addView(hero,margin(19));
        eyebrow = text(hero,"",12,teal,true,0);
        eyebrow.setLetterSpacing(.10f);
        headline = text(hero,"",23,ink,true,6);
        headline.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        subtitle = text(hero,"",15,quiet,false,6);
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(teal));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(tint));
        progress.setMax(CheckRun.COUNT);
        hero.addView(progress,margin(14));
        primary = action(hero,"Run all checks",true,17,() -> {
            if (findings == null) begin(); else copy();
        });
        preview = action(hero,"Preview Discover",false,8,() -> {
            if (current != null) current.preview();
        });
        rerun = action(hero,"Run again",false,8,this::begin);
        software = text(body,"",14,quiet,false,15);
        results = col(0);
        body.addView(results,margin(0));
        foot = text(body,"",13,quiet,false,17);
        if (saved != null) {
            findings = saved.getSerializable("last", Finding[].class);
            versions = saved.getString("versions", "Versions unavailable");
            interrupted = saved.getBoolean("interrupted");
        }
        setContentView(screen);
        WindowInsetsController ic = getWindow().getInsetsController();
        int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        if (ic != null) ic.setSystemBarsAppearance(dark ? 0 : flags, flags);
        render();
    }

    private void begin() {
        if (isFinishing() || isDestroyed()) return;
        if (current != null) current.close();
        findings = null;
        interrupted = false;
        current = new CheckRun(this, marker, this);
        screen.scrollTo(0,0);
        render();
        current.start();
    }

    private void render() {
        results.removeAllViews();
        boolean finished = findings != null, busy = current != null && !finished;
        boolean ready = finished && current != null && current.attached();
        primary.setVisibility(busy ? View.GONE : View.VISIBLE);
        primary.setText(finished ? "Copy report" : "Run all checks");
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        preview.setVisibility(ready ? View.VISIBLE : View.GONE);
        rerun.setVisibility(finished ? View.VISIBLE : View.GONE);
        software.setVisibility(finished ? View.VISIBLE : View.GONE);
        eyebrow.setTextColor(teal);
        foot.setText("Results stay on this device. The report contains device and app versions, panel listings, widget names and test outcomes. No account or feed content is collected.");
        if (busy) {
            progress(0);
            headline.setText("Checking compatibility…");
            subtitle.setText("Keep this screen open. The checks run independently.");
            return;
        }
        if (!finished) {
            eyebrow.setText(interrupted ? "PAUSED" : "ON THIS DEVICE");
            headline.setText(interrupted ? "Check interrupted" : "Can Google supply a panel?");
            subtitle.setText("Run eight local checks for native Discover support. You can keep your existing Nova companion installed.");
            text(results,"What gets checked",20,ink,true,22).setAccessibilityHeading(true);
            intro("01","Native connection","Ask Google to attach Discover to this test window.");
            intro("02","Available panels","Look for Samsung’s Media page, alternative providers and home screen widgets.");
            intro("03","Android support","Check activity embedding, a local surface and private display policy.");
            return;
        }
        Finding g = findings[0];
        software.setText(versions);
        eyebrow.setText("8 CHECKS   /   COMPLETE");
        if (g.tone == Finding.WARNING) eyebrow.setTextColor(warm);
        headline.setText(g.tone == Finding.POSITIVE ? "Google accepted the window"
                : g.state.equals("Declined") ? "Google declined the connection" : "No panel confirmed");
        subtitle.setText(ready ? "Preview the panel to see if stories load. This test uses its own window."
            : g.tone == Finding.POSITIVE ? "Last test result. Run again to reconnect the preview."
            : "Keep your current companion. Copy the report to review all eight results.");
        text(results,"Test results",21,ink,true,20).setAccessibilityHeading(true);
        text(results,"Tap any result for details.",14,quiet,false,2);
        LinearLayout group = col(0);
        group.setBackground(shape(card,22));
        results.addView(group,margin(14));
        for (int i=0; i<findings.length; i++) addRow(group, findings[i],i);
    }

    private void intro(String n,String label,String body) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.TOP);
        results.addView(line,margin(16));
        TextView index = new TextView(this);
        index.setText(n);
        index.setTextSize(13);
        index.setTypeface(Typeface.DEFAULT_BOLD);
        index.setGravity(Gravity.CENTER);
        index.setTextColor(teal);
        index.setBackground(shape(tint,13));
        line.addView(index,dp(36),dp(36));
        LinearLayout copy = col(0);
        copy.setPadding(dp(12),0,0,0);
        line.addView(copy,new LayoutParams(0,WRAP,1));
        text(copy,label,16,ink,true,0);
        text(copy,body,14,quiet,false,2);
    }

    private void addRow(LinearLayout parent, Finding f, int i) {
        if (i != 0) {
            View rule = new View(this);
            rule.setBackgroundColor(border);
            LayoutParams lp = new LayoutParams(WIDE,dp(1));
            lp.setMargins(dp(16),0,dp(16),0);
            parent.addView(rule,lp);
        }
        LinearLayout row = col(16);
        parent.addView(row,margin(0));
        LinearLayout title = new LinearLayout(this);
        title.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(title,margin(0));
        TextView label = text(title,f.title,17,ink,true,0);
        label.setLayoutParams(new LayoutParams(0,WRAP,1));
        TextView arrow = text(title,"＋",18,teal,true,0);
        arrow.setLayoutParams(new LayoutParams(WRAP,WRAP));
        text(row,f.state,14,f.tone==Finding.WARNING ? warm : f.tone==Finding.UNKNOWN ? quiet : teal,true,3);
        text(row,f.summary,14,quiet,false,5);
        TextView detail = text(row,f.detail,14,ink,false,9);
        detail.setVisibility(View.GONE);
        row.setFocusable(true);
        row.setOnClickListener(v -> {
            boolean show = detail.getVisibility() != View.VISIBLE;
            detail.setVisibility(show ? View.VISIBLE : View.GONE);
            arrow.setText(show ? "−" : "＋");
            row.setStateDescription(show ? "Expanded" : "Collapsed");
        });
    }

    @Override public void progress(int count) {
        progress.setProgress(count,true);
        eyebrow.setText(count + " OF " + CheckRun.COUNT + " CHECKS");
    }

    @Override public void complete(Finding[] rows, String softwareInfo) {
        findings = rows;
        versions = softwareInfo;
        render();
        Log.i("NovaCheck", "COMPLETE " + rows.length + " " + rows[0].state);
        for (int i=0;i<rows.length;i++)
            Log.i("NovaCheck","CHECK " + (i+1) + " " + rows[i].title + " / " + rows[i].state);
    }

    @Override public void updated(Finding g) {
        if (findings == null) return;
        findings[0] = g;
        render();
    }

    private void copy() {
        StringBuilder report = new StringBuilder("Nova Check 0.5\n").append(Provider.device())
                .append('\n').append(versions);
        for (int i=0;i<findings.length;i++)
            report.append("\n\n").append(i+1).append(". ").append(findings[i].text());
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        try {
            clipboard.setPrimaryClip(ClipData.newPlainText("Nova Check 0.5", report.toString()));
            primary.setText("Report copied");
            Log.i("NovaCheck","COPIED " + findings.length);
            primary.postDelayed(() -> { if (findings!=null) primary.setText("Copy report"); },2300);
        } catch (RuntimeException e) {
            TextView selectable = text(results,report.toString(),14,ink,false,16);
            selectable.setTextIsSelectable(true);
            selectable.post(() -> screen.smoothScrollTo(0,results.getTop()+selectable.getTop()));
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (findings != null) state.putSerializable("last",findings);
        state.putString("versions",versions);
        state.putBoolean("interrupted",interrupted || current != null && findings == null);
        super.onSaveInstanceState(state);
    }

    @Override protected void onPause() {
        if (current != null) {
            interrupted = findings == null;
            current.close();
            current = null;
            render();
        }
        super.onPause();
    }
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
