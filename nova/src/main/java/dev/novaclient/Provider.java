package dev.novaclient;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.util.Log;

import java.io.FileInputStream;
import java.security.MessageDigest;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Check the external app before sharing Nova's window or callbacks with it. */
final class Provider {
    static final String NOVA = "com.teslacoilsw.launcher";
    static final String RELAY = "dev.discoverrelay";
    static final ComponentName BRIDGE = new ComponentName(RELAY, RELAY + ".BridgeService");
    static final Executor IO = Executors.newSingleThreadExecutor();
    // GitHub release asset digest for Galgofrit/discover-relay-shizuku v0.1.0.
    private static final String SHA256 =
        "910be47bb735ce76af084a5d332dc7aa624223ff54366fdd0c2f5cec788f877a";
    private static volatile String status = "Waiting for Nova";
    private static volatile int windows;
    private static volatile int swipes;

    static void report(String text) {
        status = text;
        Log.i("NovaRelayClient", text);
    }

    static void attached() { windows++; }
    static void swiped() { swipes++; }

    static String diagnostics() {
        return status + "\n\nWindow requests: " + windows + "\nSwipe starts: " + swipes;
    }

    static int uid(Context context, String name) {
        try {
            return context.getPackageManager().getPackageUid(name, 0);
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return -1;
        }
    }

    static int verify(Context context) {
        try {
            ApplicationInfo app = context.getPackageManager().getApplicationInfo(RELAY, 0);
            if (!app.enabled || app.splitSourceDirs != null && app.splitSourceDirs.length > 0)
                return -1;
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            try (FileInputStream apk = new FileInputStream(app.sourceDir)) {
                byte[] buffer = new byte[32768];
                int count;
                while ((count = apk.read(buffer)) > 0) hash.update(buffer, 0, count);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : hash.digest()) hex.append(Integer.toHexString((b & 255) + 256).substring(1));
            return SHA256.contentEquals(hex) ? app.uid : -1;
        } catch (Exception e) {
            return -1;
        }
    }
}
