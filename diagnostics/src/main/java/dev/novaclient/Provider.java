package dev.novaclient;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

final class Provider {
    static final String GOOGLE = "com.google.android.googlequicksearchbox";
    static int uid(Context context, String name) {
        try { return context.getPackageManager().getPackageUid(name, 0); }
        catch (PackageManager.NameNotFoundException | RuntimeException e) { return -1; }
    }
    static String version(Context c, String name) {
        try {
            String value = c.getPackageManager().getPackageInfo(name, 0).versionName;
            return value == null ? "unknown" : value.replaceAll("[^A-Za-z0-9_. +()-]", "").trim();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) { return "not visible"; }
    }
    static String device() {
        return Build.MODEL + "  ·  Android " + Build.VERSION.RELEASE + "  ·  API " + Build.VERSION.SDK_INT;
    }
    static String versions(Context c) {
        return "Google " + version(c, GOOGLE) + "\nNova " + version(c, "com.teslacoilsw.launcher")
                + "  ·  Companion " + version(c, "com.teslacoilsw.launcherclientproxy");
    }
}
