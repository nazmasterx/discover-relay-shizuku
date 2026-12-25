package dev.novaclient;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.net.Uri;
import android.util.TypedValue;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Read-only compatibility check for three public entry points. No activity is
 * launched. An embedding declaration says nothing about the content behind it.
 */
final class Embedding {
    private static final String GOOGLE = "com.google.android.googlequicksearchbox";
    private static final String CHROME = "com.android.chrome";
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    private enum Policy {
        OPEN("Allows general embedding"),
        TRUSTED("Matches this checker's signing certificate"),
        CLOSED("No embedding opt-in for this checker"),
        UNKNOWN("Embedding policy could not be verified"),
        ABSENT("No public entry resolved");

        final String description;
        Policy(String description) { this.description = description; }
    }

    static Finding inspect(Context context) {
        Policy google = check(context, launcher(GOOGLE));
        Policy link = check(context, new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://google.com/discover"))
                .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(GOOGLE));
        Policy chrome = check(context, launcher(CHROME));
        String detail = "Google app  ·  " + google.description
                + "\nGoogle /discover link  ·  " + link.description
                + "\nChrome app  ·  " + chrome.description
                + "\n\nOnly declared entry points were checked. The link may open a generic page."
                + " No app was opened or website contacted.";
        String title = "Activity embedding";
        int clear = 0;
        boolean unknown = false;
        for (Policy p : new Policy[]{google, link, chrome}) {
            if (p == Policy.OPEN || p == Policy.TRUSTED)
                return new Finding(title, "Lead", "An entry allows embedding. Discover content remains unverified.",
                        detail, Finding.NEUTRAL);
            if (p == Policy.CLOSED) clear++;
            if (p == Policy.UNKNOWN) unknown = true;
        }
        if (unknown || clear == 0)
            return new Finding(title, "Inconclusive", "No confirmed opt-in. Some declarations were unavailable.",
                    detail, Finding.UNKNOWN);
        return new Finding(title, "No opt-in", "None of the resolved entries opted in for this checker.",
                detail, Finding.NEUTRAL);
    }

    private static Intent launcher(String name) {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(name);
    }

    private static Policy check(Context context, Intent request) {
        PackageManager pm = context.getPackageManager();
        try {
            int flags = Intent.ACTION_VIEW.equals(request.getAction()) ? PackageManager.MATCH_DEFAULT_ONLY : 0;
            ResolveInfo resolved = pm.resolveActivity(request, flags);
            ActivityInfo info = resolved == null ? null : resolved.activityInfo;
            if (info == null) return Policy.ABSENT;
            if (!request.getPackage().equals(info.packageName)) return Policy.UNKNOWN;
            if (!info.enabled || !info.exported || !info.applicationInfo.enabled
                    || (info.permission != null && context.checkSelfPermission(info.permission)
                        != PackageManager.PERMISSION_GRANTED)) return Policy.ABSENT;

            // Android applies the target's policy when the public entry is an alias.
            if (info.targetActivity != null) {
                info = pm.getActivityInfo(new ComponentName(info.packageName, info.targetActivity), 0);
                if (!info.enabled || !request.getPackage().equals(info.packageName)) return Policy.UNKNOWN;
            }
            boolean unreadable = false;
            for (String digest : info.getKnownActivityEmbeddingCerts()) {
                byte[] cert = digestBytes(digest);
                if (cert == null) unreadable = true;
                else if (pm.hasSigningCertificate(context.getPackageName(), cert, PackageManager.CERT_INPUT_SHA256))
                    return Policy.TRUSTED;
            }
            Policy general = publicOptIn(pm.getResourcesForApplication(info.applicationInfo), info);
            return unreadable && general == Policy.CLOSED ? Policy.UNKNOWN : general;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            return Policy.UNKNOWN;
        }
    }

    // Android's trusted-host declarations use 32-byte SHA-256 digests in hex.
    static byte[] digestBytes(String hex) {
        if (hex == null || !hex.matches("[A-Fa-f0-9]{64}")) return null;
        byte[] bytes = new byte[32];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }

    private static Policy publicOptIn(Resources res, ActivityInfo info) {
        // Split installs can return a locale or density manifest for the default
        // asset lookup. Use only cookies supplied for public label/icon resources.
        Set<Integer> cookies = new LinkedHashSet<>();
        for (int id : new int[]{info.applicationInfo.icon, info.applicationInfo.labelRes,
                info.icon, info.labelRes}) {
            if (id == 0) continue;
            try {
                TypedValue value = new TypedValue();
                res.getValue(id, value, true);
                if (value.type == TypedValue.TYPE_STRING && value.assetCookie > 0)
                    cookies.add(value.assetCookie);
            } catch (Resources.NotFoundException ignored) { }
        }
        cookies.add(0);
        for (int cookie : cookies) {
            try (XmlResourceParser xml = cookie == 0
                    ? res.getAssets().openXmlResourceParser("AndroidManifest.xml")
                    : res.getAssets().openXmlResourceParser(cookie, "AndroidManifest.xml")) {
                Policy value = readTarget(res, xml, info.packageName, info.name);
                if (value != Policy.UNKNOWN) return value;
            } catch (IOException | XmlPullParserException | Resources.NotFoundException ignored) { }
        }
        return Policy.UNKNOWN;
    }

    private static Policy readTarget(Resources res, XmlResourceParser xml, String pkg, String target)
            throws IOException, XmlPullParserException {
        Policy inherited = Policy.UNKNOWN;
        boolean valid = false;
        for (int event = xml.next(); event != XmlPullParser.END_DOCUMENT; event = xml.next()) {
            if (event != XmlPullParser.START_TAG) continue;
            if (xml.getDepth() == 1) {
                if (!"manifest".equals(xml.getName())
                        || !pkg.equals(xml.getAttributeValue(null, "package"))
                        || xml.getAttributeValue(null, "split") != null) return Policy.UNKNOWN;
                valid = true;
            } else if (valid && xml.getDepth() == 2 && "application".equals(xml.getName())) {
                inherited = option(res, xml, Policy.CLOSED);
            } else if (valid && xml.getDepth() == 3 && "activity".equals(xml.getName())
                    && target.equals(fullName(pkg, xml.getAttributeValue(ANDROID, "name")))) {
                return option(res, xml, inherited);
            }
        }
        // Absence in a particular resource set is not proof that the entry opted out.
        return Policy.UNKNOWN;
    }

    static String fullName(String pkg, String name) {
        if (name == null || name.isEmpty()) return null;
        if (name.startsWith(".")) return pkg + name;
        return name.indexOf('.') < 0 ? pkg + "." + name : name;
    }

    private static Policy option(Resources res, XmlResourceParser xml, Policy fallback) {
        String attr = "allowUntrustedActivityEmbedding";
        String value = xml.getAttributeValue(ANDROID, attr);
        if (value == null) return fallback;
        int resource = xml.getAttributeResourceValue(ANDROID, attr, 0);
        if (resource != 0) return res.getBoolean(resource) ? Policy.OPEN : Policy.CLOSED;
        if ("true".equals(value) || "1".equals(value) || "-1".equals(value)) return Policy.OPEN;
        if ("false".equals(value) || "0".equals(value)) return Policy.CLOSED;
        return Policy.UNKNOWN;
    }
}
