package dev.novaclient;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;
import android.util.Log;
import java.util.TreeSet;

/** Minimal, in-memory diagnostics. No account, card or browsing history. */
final class Provider {
    static final String NOVA = "com.teslacoilsw.launcher";
    static final String GOOGLE = "com.google.android.googlequicksearchbox";
    static String status = "Waiting for Nova";
    static int swipes;
    static boolean novaActive;

    static void report(String message) {
        status = message;
        Log.i("NovaNative", message);
    }

    static int uid(Context context, String name) {
        try {
            return context.getPackageManager().getPackageUid(name, 0);
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return -1;
        }
    }

    static String version(Context context) {
        try {
            String name = context.getPackageManager().getPackageInfo(GOOGLE, 0).versionName;
            return name == null ? "Unknown version" : name;
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return "Unavailable";
        }
    }

    static String widgetNames(Context context) {
        try {
            TreeSet<String> names = new TreeSet<>();
            for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(context)
                    .getInstalledProvidersForPackage(GOOGLE, Process.myUserHandle())) {
                String label = info.loadLabel(context.getPackageManager());
                if (label != null && !label.trim().isEmpty()) names.add(label.trim());
            }
            return names.isEmpty() ? "None visible" : String.join("  ·  ", names);
        } catch (RuntimeException e) {
            return "Widget list unavailable";
        }
    }
}
