package dev.novaclient;

import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import rikka.shizuku.Shizuku;

/** State shared only within our app process. No permission prompt on startup. */
final class Provider {
    static final String NOVA = "com.teslacoilsw.launcher";
    static final String GOOGLE = "com.google.android.googlequicksearchbox";
    private static volatile String status = "Waiting for Nova";
    private static int windows, swipes;

    static void report(String text) {
        status = text;
        Log.i("NovaRelayClient", text);
    }

    static void attached() { windows++; }
    static void swiped() { swipes++; }

    static String diagnostics() {
        return status + "\nWindow requests: " + windows + "   ·   Swipe starts: " + swipes;
    }

    static int uid(Context context, String name) {
        try {
            return context.getPackageManager().getPackageUid(name, 0);
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return -1;
        }
    }

    static boolean running() {
        try { return Shizuku.pingBinder(); }
        catch (RuntimeException unavailable) { return false; }
    }

    static boolean granted() {
        try {
            return running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException unavailable) { return false; }
    }
}
