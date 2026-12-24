package dev.novaclient;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

public final class StatusActivity extends Activity implements Panel.Listener {
    private static final int BG=0xff0c1522, CARD=0xff182538, INK=0xfff3f7ff,
        BODY=0xffbfd0e4, MINT=0xff91ebce;
    private final LinearLayout[] cards = new LinearLayout[3];
    private final TextView[] marks = new TextView[3];
    private TextView setup, stats;
    private Button permission, test;
    private Panel demo;

    private int d(int dp) { return Math.round(getResources().getDisplayMetrics().density * dp); }
    private GradientDrawable tile(int fill, int edge) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(d(18));
        if (edge != 0) shape.setStroke(d(1), edge);
        return shape;
    }
    private LinearLayout box(int direction) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(direction);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }
    private TextView line(LinearLayout parent, String copy, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(copy);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(0, 1.10f);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        v.setPadding(0, d(3), 0, d(3));
        parent.addView(v);
        return v;
    }
    private void block(LinearLayout parent, View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin = d(top);
        parent.addView(v, lp);
    }
    private Button action(String title, Runnable event) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(title);
        b.setTextSize(16);
        b.setMinimumHeight(d(52));
        b.setTextColor(BG);
        b.setBackground(tile(MINT,0));
        b.setOnClickListener(v -> event.run());
        return b;
    }
    private void select(int choice) {
        for (int i=0; i<cards.length; i++) {
            boolean selected = i == choice;
            cards[i].setSelected(selected);
            cards[i].setBackground(tile(selected ? 0xff123538 : CARD, selected ? MINT : 0));
            marks[i].setText(selected ? "●" : "○");
            marks[i].setTextColor(selected ? MINT : BODY);
        }
        test.setText(choice == Provider.APP ? "Open Google" : "Preview panel");
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(d(20)+bars.left, d(16)+bars.top, d(20)+bars.right, d(32)+bars.bottom);
            return insets;
        });
        LinearLayout page = box(LinearLayout.VERTICAL);
        LinearLayout title = box(LinearLayout.HORIZONTAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.nova_mark);
        title.addView(icon, d(40), d(40));
        line(title, "   NOVA PANEL    /    0.3", 13, MINT, true);
        block(page, title, 0);
        line(page, "Swipe right", 32, INK, true);
        line(page, "Choose what opens from your first home screen.", 16, BODY, false);
        for (int i=0; i<3; ++i) {
            final int index = i;
            LinearLayout row = cards[i] = box(LinearLayout.HORIZONTAL);
            row.setPadding(d(16), d(10), d(16), d(10));
            LinearLayout text = box(LinearLayout.VERTICAL);
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            line(text, Provider.TITLES[i], 18, INK, true);
            line(text, Provider.NOTES[i], 14, BODY, false);
            marks[i] = line(row, "", 21, MINT, false);
            marks[i].setPadding(d(12),0,0,0);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                Provider.setMode(this, index);
                select(index);
                update();
            });
            block(page, row, 10);
        }
        setup = line(page, "", 15, BODY, false);
        setup.setPadding(0,d(20),0,d(8));
        permission = action("Allow Appear on top", this::settings);
        permission.setFilterTouchesWhenObscured(true);
        block(page, permission, 4);
        test = action("Open Google", this::preview);
        block(page, test, 10);
        TextView head = line(page, "Privacy", 16, INK, true);
        head.setPadding(0,d(22),0,d(4));
        line(page, "The web options contact Google when Nova prepares the panel. They do not share your Chrome login. Use Google app for your signed-in feed. No microphone, accessibility service or debugging required.", 14, BODY, false);
        stats = line(page, "", 13, MINT, false);
        stats.setPadding(0,d(16),0,0);
        scroll.addView(page);
        select(Provider.mode(this));
        setContentView(scroll);
    }
    private void settings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "Find Nova Panel under Special access → Appear on top.", Toast.LENGTH_LONG).show();
        }
    }
    private void update() {
        boolean allowed = Settings.canDrawOverlays(this);
        String text = allowed ? "In Nova Settings → Feed page, select Google. Restart Nova, then swipe right. With infinite scroll, use Edge swipe."
            : "To slide a panel over Nova, enable Appear on top for Nova Panel. This powerful permission lets this app draw above other apps. You can revoke it in Settings.";
        if (Provider.uid(this, Provider.NOVA) < 0) text = "Nova Launcher not detected. " + text;
        setup.setText(text);
        permission.setVisibility(allowed ? View.GONE : View.VISIBLE);
        test.setVisibility(allowed || Provider.mode(this) == Provider.APP ? View.VISIBLE : View.GONE);
        stats.setText(Provider.status + "\nWindows " + Provider.windows + "    ·    Swipes " + Provider.swipes +
            "\nAnimation samples " + Provider.frames + "    ·    Long intervals " + Provider.late);
    }
    private void preview() {
        if (Provider.mode(this) == Provider.APP) { Provider.google(this); return; }
        clearPreview();
        try {
            demo = new Panel(this, this);
            if (demo.mount()) demo.open(true); else unavailable();
        } catch (RuntimeException e) { unavailable(); }
    }
    private void clearPreview() {
        Panel p = demo;
        demo = null;
        if (p != null) p.destroy();
    }
    @Override public void progress(float progress) {
        if (progress == 0f && demo != null) {
            Panel last = demo;
            stats.post(() -> { if (demo == last && !last.isVisible()) clearPreview(); });
        }
    }
    @Override public void unavailable() {
        stats.post(this::clearPreview);
        Toast.makeText(this, "Check Appear on top and try again.", Toast.LENGTH_SHORT).show();
    }
    @Override protected void onResume() { super.onResume(); update(); }
    @Override protected void onPause() { clearPreview(); super.onPause(); }
}
