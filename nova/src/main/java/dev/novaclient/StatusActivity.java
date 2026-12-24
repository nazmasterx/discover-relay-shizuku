package dev.novaclient;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.discoverrelay.RelayManager;
import rikka.shizuku.Shizuku;

/** A visible, user-initiated fallback and optional Shizuku permission. */
public final class StatusActivity extends Activity {
    private static final int REQUEST = 42;
    private TextView apps, status;
    private Button allow;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            status.postDelayed(this, 1500);
        }
    };
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> {
        if (code != REQUEST) return;
        runOnUiThread(() -> {
            if (Provider.granted()) RelayManager.get(this).start();
            render();
        });
    };

    private void render() {
        boolean running = Provider.running();
        boolean granted = Provider.granted();
        String badge = !running ? "Shizuku offline" : granted ? "Shizuku authorised" : "Permission required";
        String nova = Provider.uid(this, Provider.NOVA) >= 0 ? "Nova installed" : "Nova missing";
        apps.setText(nova + "   ·   " + badge);
        allow.setVisibility(running && !granted ? Button.VISIBLE : Button.GONE);
        String message = Provider.diagnostics();
        if (granted) {
            String issue = RelayManager.get(this).lastError();
            if (issue != null) message += "\n" + issue;
        }
        status.setText(message);
    }

    private void openGoogle() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(Provider.GOOGLE);
        try {
            if (intent == null) throw new ActivityNotFoundException();
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this, "Install or enable the Google app first.", Toast.LENGTH_LONG).show();
        }
    }

    private TextView line(LinearLayout parent, String text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        int dp = (int)getResources().getDisplayMetrics().density;
        label.setPadding(0, 10*dp, 0, 6*dp);
        parent.addView(label);
        return label;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff101b25);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(24 * getResources().getDisplayMetrics().density);
        panel.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(pad+b.left, pad+b.top, pad+b.right, pad+b.bottom);
            return insets;
        });
        int white = 0xffffffff, mint = 0xff89e2ca, blue = 0xffc4d8e9;
        line(panel, "NOVA RELAY    /    0.2 TEST", 13, mint);
        line(panel, "Google Discover", 28, white);
        line(panel, "Without Shizuku", 19, mint);
        line(panel, "In Nova, set Feed page to None. Under Gestures & inputs, assign Swipe right to Apps → Google if available. This opens the Google app separately.", 16, blue);
        Button google = new Button(this);
        google.setText("Open Google");
        google.setOnClickListener(v -> openGoogle());
        panel.addView(google);
        line(panel, "Native panel", 19, mint);
        line(panel, "Relay is built in. This experimental mode needs a running Shizuku service and broad shell access. Only authorise it if you trust this build. You can revoke access in Shizuku.", 16, blue);
        apps = line(panel, "", 16, white);
        allow = new Button(this);
        allow.setText("Request Shizuku access");
        allow.setOnClickListener(v -> {
            try { if (Provider.running()) Shizuku.requestPermission(REQUEST); }
            catch (RuntimeException e) {
                Toast.makeText(this, "Check Shizuku and try again.", Toast.LENGTH_LONG).show();
            }
        });
        panel.addView(allow);
        line(panel, "Once authorised, select Google on Nova’s Feed page. Restart Nova and swipe right from the first page.", 16, blue);
        status = line(panel, "", 15, mint);
        line(panel, "These counts reset when the process stops. A connection does not confirm that cards are visible.", 14, blue);
        scroll.addView(panel);
        setContentView(scroll);
        Shizuku.addRequestPermissionResultListener(permission);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh.run();
    }

    @Override protected void onPause() {
        status.removeCallbacks(refresh);
        super.onPause();
    }

    @Override protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permission);
        super.onDestroy();
    }
}
