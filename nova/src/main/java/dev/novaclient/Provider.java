package dev.novaclient;

import android.content.Context;
import android.app.ActivityOptions;
import android.os.Build;
import android.window.SplashScreen;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Routing only. Counters are local, transient and contain no URLs or gesture history. */
final class Provider {
    static final String NOVA = "com.teslacoilsw.launcher";
    static final String GOOGLE = "com.google.android.googlequicksearchbox";
    static final int APP = 0, WEB = 1, NEWS = 2;
    static final String[] TITLES = {"Google app", "Discover on the web", "Google News UK"};
    static final String[] NOTES = {
        "Drag a preview with your finger. Release to open Google, which may resume your last screen.",
        "Slide in google.com. Cards depend on Google and your region. This panel has its own browser session.",
        "Slide in the UK edition of Google News. These headlines are separate from Discover."
    };
    static String status = "Waiting for Nova";
    static int windows, swipes, frames, late;
    static volatile int launches;

    static int timing(Context c) {
        int n=c.getSharedPreferences("panel",0).getInt("reveal",1);
        return n>=0 && n<=2 ? n : 1;
    }
    static void setTiming(Context c,int n) {
        if (n<0 || n>2) return;
        c.getSharedPreferences("panel",0).edit().putInt("reveal",n).apply();
    }
    static int mode(Context c) {
        return Math.min(NEWS, Math.max(APP, c.getSharedPreferences("panel", 0).getInt("source", APP)));
    }
    static void setMode(Context c, int m) {
        c.getSharedPreferences("panel", 0).edit().putInt("source", m).apply();
    }
    static int uid(Context c, String name) {
        try { return c.getPackageManager().getPackageUid(name, 0); }
        catch (PackageManager.NameNotFoundException | SecurityException e) { return -1; }
    }
    static boolean google(Context c) {
        try {
            Intent launch = c.getPackageManager().getLaunchIntentForPackage(GOOGLE);
            if (launch == null) {
                Toast.makeText(c, "Enable the Google app first.", Toast.LENGTH_SHORT).show();
                return false;
            }
            // The stock launcher intent preserves the existing Google task. Android
            // may still supply system animations or a Google-owned starting window.
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            Bundle options = null;
            if (Build.VERSION.SDK_INT >= 33) {
                options = ActivityOptions.makeBasic()
                    .setSplashScreenStyle(SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR).toBundle();
            }
            c.startActivity(launch, options);
            launches++;
            return true;
        } catch (RuntimeException e) {
            Toast.makeText(c, "Google could not open.",Toast.LENGTH_SHORT).show();
            return false;
        }
    }
    static boolean article(Context c, Uri uri) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) ||
            uri.getHost() == null || uri.getUserInfo() != null) return false;
        // Standard Custom Tabs intent. No linked session, referrer, login token or custom headers.
        Bundle options = new Bundle();
        options.putBinder("android.support.customtabs.extra.SESSION", null);
        Intent intent = new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE);
        intent.putExtras(options);
        return launch(c, intent);
    }
    private static boolean launch(Context c, Intent intent) {
        try {
            c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Toast.makeText(c, "Could not open this app or link.", Toast.LENGTH_SHORT).show();
            return false;
        }
    }
}
