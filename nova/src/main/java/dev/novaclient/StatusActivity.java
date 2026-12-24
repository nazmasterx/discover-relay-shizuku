package dev.novaclient;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Read-only diagnostics. No touch coordinates, URIs, account details or content. */
public final class StatusActivity extends Activity {
    private TextView apps, status;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            status.setText(Provider.diagnostics());
            status.postDelayed(this, 1000);
        }
    };

    private TextView line(LinearLayout parent, String text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setPadding(0, 0, 0, (int)(20 * getResources().getDisplayMetrics().density));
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
        line(panel, "NOVA RELAY CLIENT   /   TEST 01", 13, 0xff89e2ca);
        line(panel, "Feed connection", 28, 0xffffffff);
        apps = line(panel, "", 17, 0xffc4d8e9);
        status = line(panel, "", 19, 0xff89e2ca);
        line(panel, "In Nova Settings, open Feed page and choose Google. Restart Nova, then swipe right from the first page. With infinite scroll, use Edge swipe.", 16, 0xffc4d8e9);
        line(panel, "Counts reset when Android closes the process. A connection alone does not confirm visible stories. This client needs no permissions.", 14, 0xffa8bdcc);
        scroll.addView(panel);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh.run();
        apps.setText("Checking installed apps…");
        Provider.IO.execute(() -> {
            String nova = Provider.uid(this, Provider.NOVA) >= 0 ? "Nova installed" : "Nova missing";
            String relay = Provider.uid(this, Provider.RELAY) < 0 ? "Discover Relay missing"
                : Provider.verify(this) >= 0 ? "Relay 0.1.0 APK matches release" : "Relay APK unverified. Connection blocked.";
            runOnUiThread(() -> apps.setText(nova + "\n" + relay));
        });
    }

    @Override protected void onPause() {
        status.removeCallbacks(refresh);
        super.onPause();
    }
}
