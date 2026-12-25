package dev.novaclient;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Process;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Read-only, current-profile declarations. No widget IDs, connections or app launches. */
final class Catalog {
    private Catalog() {}

    private static final String OVERLAY = "com.android.launcher3.WINDOW_OVERLAY";
    private static final Pattern DISCOVER = Pattern.compile("(?i)\\bdiscover\\b");

    static List<Finding> inspect(Context c) {
        // Package-scoped requests also exclude the user's existing companion and this APK.
        Uri client = new Uri.Builder().scheme("app")
                .encodedAuthority(c.getPackageName() + ":" + Process.myUid())
                .appendQueryParameter("v", "7").appendQueryParameter("cv", "9").build();
        PackageManager pm = c.getPackageManager();
        Source google = new Source(pm, client, "Google", "com.google.android.googlequicksearchbox");
        Source home = new Source(pm, client, "One UI Home", "com.sec.android.app.launcher");
        Source chrome = new Source(pm, client, "Chrome", "com.android.chrome");
        Source news = new Source(pm, client, "Google News", "com.google.android.apps.magazines");
        Source samsung = new Source(pm, client, "Samsung News", "com.samsung.android.app.spage");

        List<Finding> findings = new ArrayList<>();
        findings.add(google.panel("Google service",
                "Google advertises a launcher service. Its response is tested separately.",
                "Google did not list a matching public launcher panel."));
        findings.add(home.panel("Samsung Media page",
                "One UI Home lists a panel. Its contents and access rules are unverified.",
                "One UI Home listed no matching launcher service."));
        findings.add(alternatives(pm, client, chrome, news, samsung));
        findings.add(widgets(c, google, home, chrome, news, samsung));
        return findings;
    }

    private static final class Source {
        final String name, pkg;
        private String version = "Version unavailable";
        private String skip;
        private boolean inspected;
        private int listed;
        private int guarded;

        Source(PackageManager pm, Uri client, String name, String pkg) {
            this.name = name;
            this.pkg = pkg;
            try {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0));
                if (info.versionName != null) version = clean(info.versionName);
                if (info.applicationInfo != null && !info.applicationInfo.enabled) {
                    skip = "Disabled";
                    return;
                }
            } catch (PackageManager.NameNotFoundException e) {
                skip = "Not visible";
                return;
            } catch (RuntimeException e) {
                skip = "App details unavailable";
                return;
            }

            try {
                Intent request = new Intent(OVERLAY).setPackage(pkg).setData(client);
                int matches = 0;
                int permissions = 0;
                for (ResolveInfo match : pm.queryIntentServices(request,
                        PackageManager.ResolveInfoFlags.of(0))) {
                    ServiceInfo service = match.serviceInfo;
                    if (service == null || !pkg.equals(service.packageName)
                            || !service.enabled || !service.exported) continue;
                    matches++;
                    if (service.permission != null && !service.permission.isEmpty()) permissions++;
                }
                listed = matches;
                guarded = permissions;
                inspected = true;
            } catch (RuntimeException unavailable) {
                // Keep widget metadata independent when an OEM does not return service metadata.
            }
        }

        String evidence() {
            String prefix = name + "  ·  " + version + "  ·  ";
            if (skip != null) return prefix + skip;
            if (!inspected) return prefix + "Panel query unavailable";
            return prefix + listed + " listed  ·  " + guarded + " requiring a permission";
        }

        Finding panel(String title, String present, String missing) {
            if (!inspected) {
                return new Finding(title, skip == null || skip.length() > 12 ? "Unknown" : skip,
                        "Could not check " + name + " in this profile.", evidence(), Finding.UNKNOWN);
            }
            String state = listed == 0 ? "None listed" : guarded == listed ? "Permission" : "Listed";
            String detail = evidence() + "\nOnly enabled, exported services matching the launcher overlay request count.";
            return new Finding(title, state, listed > 0 ? present : missing, detail, Finding.NEUTRAL);
        }
    }

    private static Finding alternatives(PackageManager pm, Uri client, Source... sources) {
        List<String> hits = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        int queried = 0;
        for (Source s : sources) {
            if (s.inspected) queried++;
            if (s.listed > 0) hits.add(s.name);
            lines.add(s.evidence());
        }
        // Count further apps matching only this advertised interoperability action.
        // Never bind these results or include their identities in the report.
        int additional = -1;
        try {
            TreeSet<String> others = new TreeSet<>();
            for (ResolveInfo match : pm.queryIntentServices(new Intent(OVERLAY).setData(client),
                    PackageManager.ResolveInfoFlags.of(0))) {
                ServiceInfo svc = match.serviceInfo;
                if (svc == null || !svc.enabled || !svc.exported || svc.packageName == null) continue;
                String name = svc.packageName;
                if (name.equals(Provider.GOOGLE) || name.equals("com.sec.android.app.launcher")
                        || name.equals("com.teslacoilsw.launcherclientproxy")
                        || name.equals("com.teslacoilsw.launcher")) continue;
                boolean known = false;
                for (Source src : sources) if (src.pkg.equals(name)) known = true;
                if (!known) others.add(name);
            }
            additional = others.size();
            lines.add("Other apps advertising this launcher interface  ·  " + additional
                    + " (names omitted). The existing Nova companion is excluded.");
        } catch (RuntimeException e) { lines.add("Additional launcher listings unavailable."); }
        lines.add("Google News and Samsung News are separate products. A listing does not establish Discover support.");
        String description = queried == 0 ? "No alternative app could be checked in this profile."
                : hits.isEmpty() ? "No other panel was listed by the apps we could check."
                : String.join(", ", hits) + " advertised a panel. Its feed is unverified.";
        if (additional > 0) {
            return new Finding("Other panels", "Listed", "Additional launcher panels were listed. Their contents are unverified.",
                    String.join("\n", lines), Finding.NEUTRAL);
        }
        return new Finding("Other panels",
                queried == 0 ? "Unknown" : hits.isEmpty() ? "None listed" : "Listed",
                description, String.join("\n", lines), queried == 0 ? Finding.UNKNOWN : Finding.NEUTRAL);
    }

    private static Finding widgets(Context c, Source... sources) {
        AppWidgetManager manager;
        try {
            manager = AppWidgetManager.getInstance(c);
        } catch (RuntimeException unavailable) {
            manager = null;
        }
        PackageManager pm = c.getPackageManager();
        List<String> lines = new ArrayList<>();
        int checked = 0;
        int count = 0;
        int unknownLabels = 0;
        boolean named = false;
        for (Source s : sources) {
            String prefix = s.name + "  ·  ";
            if (s.skip != null) {
                lines.add(prefix + s.skip);
                continue;
            }
            if (manager == null) {
                lines.add(prefix + "Widget service unavailable");
                continue;
            }
            try {
                TreeSet<String> labels = new TreeSet<>();
                int widgets = 0;
                int unknown = 0;
                for (AppWidgetProviderInfo w : manager.getInstalledProvidersForPackage(
                        s.pkg, Process.myUserHandle())) {
                    if (w.provider == null || !s.pkg.equals(w.provider.getPackageName())
                            || (w.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == 0
                            || (w.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER) != 0) continue;
                    widgets++;
                    String label;
                    try {
                        label = clean(w.loadLabel(pm));
                    } catch (RuntimeException unavailable) {
                        label = "";
                    }
                    if (label.isEmpty()) unknown++;
                    else labels.add(label);
                }
                checked++;
                count += widgets;
                unknownLabels += unknown;
                for (String label : labels) named |= DISCOVER.matcher(label).find();
                if (unknown > 0) labels.add(unknown + " unlabelled");
                lines.add(prefix + (widgets == 0 ? "None listed" : String.join(", ", labels)));
            } catch (RuntimeException unavailable) {
                lines.add(prefix + "Widget list unavailable");
            }
        }
        lines.add("Home screen picker labels only. Localised names may differ. No widget contents were read.");
        String blurb = checked == 0 ? "Android returned no usable widget lists."
                : named ? "A label mentions Discover. The widget contents are unverified."
                : count == 0 ? "The checked apps listed no home screen widgets."
                : "No readable widget label mentions Discover.";
        String state = checked == 0 ? "Unknown" : named ? "Check label" : count + " listed";
        return new Finding("Home widgets", state, blurb, String.join("\n", lines),
                checked == 0 || count > 0 && count == unknownLabels ? Finding.UNKNOWN : Finding.NEUTRAL);
    }

    private static String clean(String value) {
        if (value == null) return "";
        String oneLine = value.replaceAll("[\\p{Cc}\\p{Cf}\\p{Z}]+", " ").trim();
        if (oneLine.length() <= 80) return oneLine;
        int end = Character.isHighSurrogate(oneLine.charAt(79)) ? 79 : 80;
        return oneLine.substring(0, end) + "…";
    }
}
