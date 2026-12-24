package dev.novaclient;

import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.view.WindowManager.LayoutParams;

import com.google.android.libraries.launcherclient.ILauncherOverlay;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;
import dev.discoverrelay.RelayManager;
import rikka.shizuku.Shizuku;
import amirz.aidlbridge.IBridgeCallback;

/**
 * Nova expects its overlay immediately. AIDL Bridge returns it asynchronously.
 * Only typed window and scrolling calls cross that boundary. All session state
 * lives on the main looper. Only the authorised native mode can request a relay session.
 */
public class NovaService extends Service {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OverlaySession<ILauncherOverlay> session =
        new OverlaySession<>(error -> retry("Overlay stopped responding"));
    private Endpoint endpoint;
    private IBridgeCallback current;
    private boolean alive;
    private final Shizuku.OnBinderReceivedListener ready = () -> main.post(this::checkAccess);
    private final Shizuku.OnBinderDeadListener lost = () -> main.post(this::checkAccess);
    private final Shizuku.OnRequestPermissionResultListener permission =
        (code, result) -> main.post(this::checkAccess);
    private int bindings, attempts;
    private boolean requested;
    private final Runnable retryTask = this::connect;
    private final Runnable waiting = () -> {
        if (requested && !session.isConnected())
            Provider.report("Still waiting for overlay · check Shizuku and the Google app");
    };
    private final Runnable stable = () -> {
        if (session.isConnected()) attempts = 0;
    };

    @Override public void onCreate() {
        super.onCreate();
        alive = true;
        Shizuku.addBinderReceivedListenerSticky(ready);
        Shizuku.addBinderDeadListener(lost);
        Shizuku.addRequestPermissionResultListener(permission);
    }

    private void checkAccess() {
        if (!alive || !requested) return;
        if (!Provider.granted()) {
            disconnect();
            Provider.report("Native panel paused · Shizuku access unavailable");
        } else if (current == null) {
            attempts = 0;
            main.removeCallbacks(retryTask);
            connect();
        }
    }

    @Override public IBinder onBind(Intent intent) {
        int uid = Provider.uid(this, Provider.NOVA);
        if (uid < 0) return null;
        if (endpoint == null) endpoint = new Endpoint(uid);
        bindings++;
        return endpoint;
    }

    @Override public boolean onUnbind(Intent intent) {
        if (--bindings <= 0) stopClient();
        return false;
    }

    @Override public void onDestroy() {
        alive = false;
        Shizuku.removeBinderReceivedListener(ready);
        Shizuku.removeBinderDeadListener(lost);
        Shizuku.removeRequestPermissionResultListener(permission);
        stopClient();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void stopClient() {
        boolean active = requested;
        endpoint = null;
        bindings = 0;
        requested = false;
        attempts = 0;
        session.detach(o -> o.windowDetached(false));
        session.clear();
        disconnect();
        if (active) Provider.report("Nova unbound");
    }

    private void disconnect() {
        main.removeCallbacks(retryTask);
        main.removeCallbacks(waiting);
        main.removeCallbacks(stable);
        session.disconnected();
        if (current != null) {
            current = null;
            RelayManager.get(this).releaseClients();
        }
    }

    private void retry(String reason) {
        disconnect();
        if (!requested) return;
        if (++attempts <= 3) {
            Provider.report(reason + " · retry " + attempts);
            main.postDelayed(retryTask, 500L << attempts);
        } else {
            Provider.report(reason + ". Check Shizuku and restart Nova.");
        }
    }

    private void connect() {
        if (!alive || !requested || current != null) return;
        if (!Provider.granted()) {
            Provider.report("Native panel needs Shizuku authorisation");
            return;
        }
        // One owner per process. Discard callbacks queued before unbind/retry.
        current = new IBridgeCallback.Stub() {
            @Override public void onServiceConnected(ComponentName source, IBinder handle) {
                main.post(() -> {
                    if (current != this || !alive) return;
                    if (!Provider.granted()) { checkAccess(); return; }
                    if (handle == null) { retry("Empty overlay"); return; }
                    main.removeCallbacks(waiting);
                    main.removeCallbacks(stable);
                    Provider.report("Overlay connected");
                    session.connected(ILauncherOverlay.Stub.asInterface(handle));
                    if (session.isConnected()) main.postDelayed(stable, 15000);
                });
            }

            @Override public void onServiceDisconnected(ComponentName source) {
                main.post(() -> {
                    if (current != this || !alive) return;
                    main.removeCallbacks(stable);
                    main.removeCallbacks(waiting);
                    session.disconnected();
                    Provider.report("Waiting for the built-in relay to reconnect");
                    main.postDelayed(waiting, 12000);
                });
            }
        };
        Provider.report("Waiting for the built-in relay");
        main.postDelayed(waiting, 12000);
        RelayManager.get(this).request(current, BIND_AUTO_CREATE, null);
    }

    private final class Endpoint extends ILauncherOverlay.Stub {
        private final int novaUid;
        Endpoint(int uid) { novaUid = uid; }

        @Override public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code >= IBinder.FIRST_CALL_TRANSACTION && code <= IBinder.LAST_CALL_TRANSACTION
                    && Binder.getCallingUid() != novaUid) {
                throw new SecurityException("Only Nova may use this companion");
            }
            return super.onTransact(code, data, reply, flags);
        }

        private void submit(Runnable event) {
            main.post(() -> {
                if (endpoint != this) return;
                if (!requested) {
                    requested = true;
                    connect();
                }
                event.run();
            });
        }

        @Override public void windowAttached(LayoutParams lp, ILauncherOverlayCallback cb, int flags) {
            if (lp == null || cb == null) return;
            submit(() -> {
                Provider.attached();
                session.attach(o -> o.windowAttached(lp, cb, flags));
            });
        }

        @Override public void windowAttached2(Bundle bundle, ILauncherOverlayCallback cb) {
            if (bundle == null || cb == null) return;
            submit(() -> {
                Provider.attached();
                session.attach(o -> o.windowAttached2(bundle, cb));
            });
        }

        @Override public void windowDetached(boolean changing) {
            submit(() -> session.detach(o -> o.windowDetached(changing)));
        }

        @Override public void onPause() { submit(() -> session.activity(ILauncherOverlay::onPause)); }
        @Override public void onResume() { submit(() -> session.activity(ILauncherOverlay::onResume)); }
        @Override public void setActivityState(int state) {
            submit(() -> session.activity(o -> o.setActivityState(state)));
        }
        @Override public void startScroll() {
            submit(() -> {
                Provider.swiped();
                session.gesture(ILauncherOverlay::startScroll);
            });
        }
        @Override public void onScroll(float p) {
            if (Float.isFinite(p)) submit(() -> session.gesture(o -> o.onScroll(p)));
        }
        @Override public void endScroll() { submit(() -> session.gesture(ILauncherOverlay::endScroll)); }
        @Override public void closeOverlay(int flags) {
            submit(() -> session.gesture(o -> o.closeOverlay(flags)));
        }
        @Override public void openOverlay(int flags) {
            submit(() -> session.gesture(o -> o.openOverlay(flags)));
        }

        // Nova can check availability before attaching. Do not block its binder
        // thread on a remote call, and do not offer search or microphone control.
        @Override public boolean hasOverlayContent() { return true; }
        @Override public void requestVoiceDetection(boolean start) {}
        @Override public String getVoiceSearchLanguage() { return ""; }
        @Override public boolean isVoiceDetectionRunning() { return false; }
        @Override public void unusedMethod() {}
        @Override public boolean startSearch(byte[] data, Bundle bundle) { return false; }
    }
}
