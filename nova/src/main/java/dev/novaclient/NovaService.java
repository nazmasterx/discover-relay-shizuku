package dev.novaclient;

import android.app.Service;
import android.content.*;
import android.content.res.Configuration;
import android.os.*;
import android.provider.Settings;
import android.view.WindowManager.LayoutParams;
import com.google.android.libraries.launcherclient.ILauncherOverlay;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;

/** Nova supplies only gesture/lifecycle events. No Google overlay API or privileged bridge. */
public class NovaService extends Service implements Panel.Listener {
    private final Handler main = new Handler(Looper.getMainLooper(), msg -> {
        if (this.endpoint == msg.obj && this.panel != null && this.callback != null)
            this.panel.move(Float.intBitsToFloat(msg.arg1), msg.getWhen());
        return true;
    });
    private final OverlaySession<Panel> session = new OverlaySession<>(e -> unavailable());
    private Endpoint endpoint;
    private int bindings;
    private Panel panel;
    private ILauncherOverlayCallback callback;
    private IBinder.DeathRecipient death;
    private final BroadcastReceiver off = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction()) && panel != null) panel.hide();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        registerReceiver(off, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    @Override public IBinder onBind(Intent intent) {
        int uid = Provider.uid(this, Provider.NOVA);
        if (uid < 0) return null;
        if (endpoint == null) endpoint = new Endpoint(uid);
        bindings++;
        return endpoint;
    }

    @Override public boolean onUnbind(Intent intent) {
        if (--bindings <= 0) reset();
        return false;
    }

    @Override public void onDestroy() {
        unregisterReceiver(off);
        reset();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (panel != null && level >= TRIM_MEMORY_UI_HIDDEN) panel.trim();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (panel != null) panel.configurationChanged();
    }

    private void reset() {
        endpoint = null;
        bindings = 0;
        detach();
        session.clear();
    }

    private void detach() {
        if (panel != null) panel.destroy();
        panel = null;
        session.clear();
        if (callback != null) {
            try { callback.overlayStatusChanged(0); } catch (RemoteException ignored) {}
            if (death != null) {
                try { callback.asBinder().unlinkToDeath(death, 0); }
                catch (java.util.NoSuchElementException ignored) {}
            }
        }
        death = null;
        callback = null;
        Provider.status = "Window detached";
    }

    @Override public void progress(float p) {
        if (callback == null) return;
        try { callback.overlayScrollChanged(p); }
        catch (RemoteException gone) { unavailable(); }
    }

    @Override public void unavailable() {
        ILauncherOverlayCallback old = callback;
        main.post(() -> {
            if (callback == old) {
                detach();
                Provider.status = "Window unavailable · check Appear on top and restart Nova";
            }
        });
    }

    private void attach(ILauncherOverlayCallback cb) {
        if (cb == null) return;
        if (callback != null && callback.asBinder() != cb.asBinder()) detach();
        Provider.windows++;
        try {
            if (callback == null) {
                callback = cb;
                death = () -> main.post(() -> { if (callback == cb) detach(); });
                cb.asBinder().linkToDeath(death, 0);
            }
            if (panel == null) panel = new Panel(this, this);
            if (!panel.mount()) { unavailable(); return; }
            session.connected(panel);
            session.attach(p -> { if (!p.isVisible()) p.resumed(true); });
            cb.overlayStatusChanged(1);
            Provider.status = "Nova window connected";
        } catch (RemoteException | RuntimeException e) { unavailable(); }
    }

    private final class Endpoint extends ILauncherOverlay.Stub {
        private final int uid;
        Endpoint(int uid) { this.uid = uid; }
        @Override public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code >= IBinder.FIRST_CALL_TRANSACTION && code <= IBinder.LAST_CALL_TRANSACTION
                    && Binder.getCallingUid() != uid)
                throw new SecurityException("Only Nova may use this service");
            return super.onTransact(code, data, reply, flags);
        }
        private void submit(Runnable task) {
            main.post(() -> { if (endpoint == this) task.run(); });
        }
        @Override public void windowAttached(LayoutParams lp, ILauncherOverlayCallback cb, int flags) {
            submit(() -> attach(cb));
        }
        @Override public void windowAttached2(Bundle bundle, ILauncherOverlayCallback cb) {
            submit(() -> attach(cb));
        }
        @Override public void windowDetached(boolean changing) { submit(NovaService.this::detach); }
        @Override public void onPause() { submit(() -> session.activity(p -> p.resumed(false))); }
        @Override public void onResume() { submit(() -> session.activity(p -> p.resumed(true))); }
        @Override public void setActivityState(int state) {
            if ((state & 2) != 0) onResume(); else onPause();
        }
        @Override public void startScroll() {
            long when = SystemClock.uptimeMillis();
            submit(() -> { Provider.swipes++; session.gesture(p -> p.start(when)); });
        }
        @Override public void onScroll(float p) {
            // Pool messages, preserve Binder order, and apply only one translation per frame.
            if (Float.isFinite(p)) main.obtainMessage(1, Float.floatToIntBits(p), 0, this).sendToTarget();
        }
        @Override public void endScroll() {
            long when = SystemClock.uptimeMillis();
            submit(() -> session.gesture(p -> p.end(when)));
        }
        @Override public void closeOverlay(int flags) { submit(() -> session.gesture(p -> p.close(flags != 0))); }
        @Override public void openOverlay(int flags) { submit(() -> session.gesture(p -> p.open(flags != 0))); }
        @Override public boolean hasOverlayContent() { return Settings.canDrawOverlays(NovaService.this); }
        @Override public void requestVoiceDetection(boolean start) {}
        @Override public String getVoiceSearchLanguage() { return ""; }
        @Override public boolean isVoiceDetectionRunning() { return false; }
        @Override public void unusedMethod() {}
        @Override public boolean startSearch(byte[] data, Bundle bundle) { return false; }
    }
}
