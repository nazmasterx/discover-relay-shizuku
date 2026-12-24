package dev.novaclient;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.Gravity;
import android.webkit.*;
import android.widget.*;

import java.io.ByteArrayInputStream;
import java.util.function.Consumer;

/** Optional public mobile pages. Never reads the page, browser cookies or account data. */
final class WebPanel extends FrameLayout {
    private final boolean news;
    private final Consumer<Uri> openExternal;
    private final ProgressBar loading;
    private final LinearLayout failure;
    private final TextView message;
    private final int background;
    private WebView page;
    private boolean active, disposed, pending, attempted;
    private final Runnable timeout = () -> fail("The page took too long to load.");

    WebPanel(Context context, boolean news, Consumer<Uri> openExternal) {
        super(context);
        this.news = news;
        this.openExternal = openExternal;
        boolean dark = (getResources().getConfiguration().uiMode &
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xff101b25 : 0xfff5faf9;
        int accent = dark ? 0xff89e2ca : 0xff006652;
        int dp = Math.round(getResources().getDisplayMetrics().density);
        setBackgroundColor(background);
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        setImportantForContentCapture(IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);

        loading = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        loading.setIndeterminate(true);
        loading.setIndeterminateTintList(ColorStateList.valueOf(accent));
        loading.setVisibility(GONE);
        addView(loading, new LayoutParams(-1, 6 * dp, Gravity.TOP));

        failure = new LinearLayout(context);
        failure.setGravity(Gravity.CENTER);
        failure.setOrientation(LinearLayout.VERTICAL);
        failure.setPadding(24 * dp, 0, 24 * dp, 0);
        message = new TextView(context);
        message.setGravity(Gravity.CENTER);
        message.setTextSize(17);
        message.setTextColor(dark ? 0xffe5f0fa : 0xff101b25);
        message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        failure.addView(message);
        Button retry = new Button(context);
        retry.setText("Try again");
        retry.setTextColor(accent);
        retry.setBackgroundColor(background);
        retry.setOnClickListener(v -> reload());
        failure.addView(retry);
        failure.setVisibility(GONE);
        addView(failure);
    }

    void activate() {
        if (disposed || active) return;
        active = true;
        if (!attempted) reload();
        else if (page != null) {
            page.onResume();
            if (pending) armTimeout();
        }
    }

    void sleep() {
        active = false;
        removeCallbacks(timeout);
        if (page != null) page.onPause();
    }

    void reload() {
        if (disposed || !active) return;
        attempted = true;
        releasePage();
        failure.setVisibility(GONE);
        try {
            page = new WebView(getContext());
            configure(page);
            addView(page, 0, new LayoutParams(-1, -1));
            pending = true;
            loading.setVisibility(VISIBLE);
            armTimeout();
            page.loadUrl(news ? "https://news.google.com/home?hl=en-GB&gl=GB&ceid=GB:en"
                              : "https://www.google.com/");
        } catch (RuntimeException unavailable) {
            fail("Check that Android System WebView is enabled and up to date.");
        }
    }

    void dispose() {
        disposed = true;
        active = false;
        releasePage();
    }

    private void armTimeout() {
        removeCallbacks(timeout);
        postDelayed(timeout, 30000);
    }

    private void releasePage() {
        removeCallbacks(timeout);
        pending = false;
        loading.setVisibility(GONE);
        WebView old = page;
        page = null;
        if (old != null) {
            removeView(old);
            old.destroy();
        }
    }

    private void fail(String reason) {
        if (disposed) return;
        releasePage();
        message.setText(reason);
        failure.setVisibility(VISIBLE);
    }

    @SuppressWarnings("deprecation")
    private void configure(WebView view) {
        view.setBackgroundColor(background);
        view.setSaveEnabled(false);
        view.setVerticalScrollBarEnabled(true);
        WebSettings settings = view.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);
        settings.setSavePassword(false);
        settings.setSaveFormData(false);
        settings.setGeolocationEnabled(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportMultipleWindows(false); // Route user-tapped target=_blank articles via the main navigation guard.
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false);
        view.setDownloadListener((url, agent, disposition, type, length) -> {});
        view.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) {
                request.deny();
            }
        });
        view.setWebViewClient(new Client());
    }

    private static boolean https(Uri uri) {
        return "https".equals(uri.getScheme()) && uri.getHost() != null &&
                !uri.getHost().isEmpty() && uri.getHost().equals(uri.getEncodedAuthority());
    }

    private boolean allowed(Uri uri) {
        if (!https(uri)) return false;
        String host = uri.getHost();
        String path = uri.getEncodedPath();
        boolean home = "/".equals(path) || "".equals(path);
        if ("consent.google.com".equals(host) || "consent.google.co.uk".equals(host))
            return home || "/m".equals(path) || "/d".equals(path) || "/save".equals(path);
        if (news) return "news.google.com".equals(host) && (home || "/home".equals(path));
        return home && ("www.google.com".equals(host) || "google.com".equals(host) ||
                "www.google.co.uk".equals(host) || "google.co.uk".equals(host));
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (view != page || !request.isForMainFrame() || !https(url)) return true;
            if (allowed(url)) return false;
            if (active && request.hasGesture() && !request.isRedirect()) openExternal.accept(url);
            return true;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            // Covers main-frame POSTs which shouldOverrideUrlLoading does not receive.
            Uri uri = request.getUrl();
            if (!https(uri) || (request.isForMainFrame() && !allowed(uri)) ||
                    "accounts.google.com".equalsIgnoreCase(uri.getHost()) ||
                    "accounts.google.co.uk".equalsIgnoreCase(uri.getHost())) {
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", null,
                        new ByteArrayInputStream(new byte[0]));
            }
            return null;
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
            if (page != view) return;
            if (!allowed(Uri.parse(url))) {
                fail("This page needs to be opened in your browser.");
                return;
            }
            pending = true;
            loading.setVisibility(VISIBLE);
            if (active) armTimeout();
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (view != page || !allowed(Uri.parse(url))) return;
            pending = false;
            removeCallbacks(timeout);
            loading.setVisibility(GONE);
        }

        @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError error) {
            if (v == page && r.isForMainFrame()) fail("Unable to load the page. Check your connection.");
        }

        @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse response) {
            if (v == page && r.isForMainFrame()) fail("The page is unavailable right now.");
        }

        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
            if (v == page) fail("The web page stopped responding.");
            return true; // Retry creates a fresh WebView, never reuse a dead renderer.
        }
    }
}
