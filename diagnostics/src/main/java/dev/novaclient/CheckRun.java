package dev.novaclient;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Four independent paths, eight user-facing results, one bounded foreground run. */
final class CheckRun {
    interface Sink {
        void progress(int done);
        void complete(Finding[] results, String versions);
        void updated(Finding result);
    }
    static final String[] TITLES = {"Google Discover", "Google service", "Samsung Media page",
            "Other panels", "Home widgets", "Activity embedding", "Local surface", "Private display"};
    static final int COUNT = TITLES.length;
    private static final Executor WORKERS = Executors.newFixedThreadPool(2);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Finding[] rows = new Finding[COUNT];
    private final PanelCheck panel;
    private final DisplayChecks displays;
    private final Context app;
    private final Sink sink;
    private String versions = "Versions unavailable";
    private int done;
    private boolean complete, stopped;

    CheckRun(Activity host, FrameLayout slot, Sink sink) {
        this.sink = sink;
        app = host.getApplicationContext();
        panel = new PanelCheck(host, f -> {
            if (stopped) return;
            if (complete) sink.updated(f);
            else put(0, f);
        });
        displays = new DisplayChecks(host, slot,
                f -> put("Local surface".equals(f.title) ? 6 : 7, f), () -> {});
    }

    void start() {
        ui.postDelayed(this::finishMissing, 15500);
        WORKERS.execute(() -> {
            String info = Provider.versions(app);
            try {
                List<Finding> result = Catalog.inspect(app);
                ui.post(() -> {
                    if (stopped || complete) return;
                    versions = info;
                    for (int i = 0; i < 4; i++) put(1 + i, result.size() > i ? result.get(i)
                            : Finding.unknown(TITLES[i + 1]));
                });
            } catch (RuntimeException e) {
                ui.post(() -> {
                    versions = info;
                    for (int i = 1; i <= 4; i++) put(i, Finding.unknown(TITLES[i]));
                });
            }
        });
        WORKERS.execute(() -> {
            try {
                Finding result = Embedding.inspect(app);
                ui.post(() -> put(5, result));
            } catch (RuntimeException e) { ui.post(() -> put(5, Finding.unknown(TITLES[5]))); }
        });
        try { displays.start(); }
        catch (RuntimeException e) {
            displays.close();
            put(6, Finding.unknown(TITLES[6]));
            put(7, Finding.unknown(TITLES[7]));
        }
        try { panel.start(); }
        catch (RuntimeException e) { panel.close(); put(0, Finding.unknown(TITLES[0])); }
    }

    private void put(int i, Finding row) {
        if (stopped || complete) return;
        if (rows[i] == null) done++;
        rows[i] = row;
        sink.progress(done);
        if (done == COUNT) {
            complete = true;
            ui.removeCallbacksAndMessages(null);
            sink.complete(Arrays.copyOf(rows, COUNT), versions);
        }
    }

    private void finishMissing() {
        if (stopped || complete) return;
        displays.close();
        if (rows[0] == null) panel.close();
        for (int i = 0; i < COUNT; i++) if (rows[i] == null) put(i, Finding.unknown(TITLES[i]));
    }

    boolean attached() { return !stopped && panel.ready(); }
    void preview() { if (complete && attached()) panel.preview(); }

    void close() {
        stopped = true;
        ui.removeCallbacksAndMessages(null);
        displays.close();
        panel.close();
    }
}
