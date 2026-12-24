package dev.novaclient;

import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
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
import amirz.aidlbridge.IBridge;
import amirz.aidlbridge.IBridgeCallback;

/**
 * Nova expects its overlay immediately. AIDL Bridge returns it asynchronously.
 * Only typed window and scrolling calls cross that boundary. All session state
 * lives on the main looper. Service binding alone never activates the provider.
 */
public class NovaService extends Service {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OverlaySession<ILauncherOverlay> session =
        new OverlaySession<>(error -> retry("Overlay stopped responding"));
    private Endpoint endpoint;
    private Bridge bridge;
    private int bindings, attempts;
    private boolean requested;
    private int generation;
    private final Runnable retryTask = this::connect;
    private final Runnable waiting = () -> {
        if (requested && !session.isConnected())
            Provider.report("Still waiting for overlay · check Discover Relay status");
    };
    private final Runnable stable = () -> {
        if (session.isConnected()) attempts = 0;
    };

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
        stopClient();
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
        generation++;
        main.removeCallbacks(retryTask);
        main.removeCallbacks(waiting);
        main.removeCallbacks(stable);
        session.disconnected();
        Bridge old = bridge;
        bridge = null;
        if (old != null) {
            try { unbindService(old); } catch (IllegalArgumentException ignored) { }
        }
    }

    private void retry(String reason) {
        disconnect();
        if (!requested) return;
        if (++attempts <= 3) {
            Provider.report(reason + " · retry " + attempts);
            main.postDelayed(retryTask, 500L << attempts);
        } else {
            Provider.report(reason + ". Check Relay and restart Nova.");
        }
    }

    private void connect() {
        if (!requested || bridge != null) return;
        int ticket = ++generation;
        Provider.report("Nova connected · checking Relay");
        Provider.IO.execute(() -> {
            int uid = Provider.verify(getApplicationContext());
            main.post(() -> {
                if (ticket != generation || !requested) return;
                if (uid < 0 || uid != Provider.uid(this, Provider.RELAY)) {
                    Provider.report("Check the installed Discover Relay APK, then restart Nova.");
                    return;
                }
                bridge = new Bridge(uid);
                Uri client = new Uri.Builder().scheme("app")
                    .encodedAuthority(getPackageName() + ":" + android.os.Process.myUid())
                    .appendQueryParameter("v", "7").appendQueryParameter("cv", "9").build();
                Intent request = new Intent("com.android.launcher3.WINDOW_OVERLAY")
                    .setComponent(Provider.BRIDGE).setData(client);
                try {
                    if (!bindService(request, bridge, BIND_AUTO_CREATE)) {
                        retry("Relay unavailable");
                    } else {
                        Provider.report("Waiting for Relay");
                    }
                } catch (SecurityException e) {
                    disconnect();
                    Provider.report("Android refused the bind");
                }
            });
        });
    }

    private final class Bridge implements ServiceConnection {
        private final int providerUid;
        private IBridgeCallback current;
        Bridge(int uid) { providerUid = uid; }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (bridge != this || !Provider.BRIDGE.equals(name)) return;
            if (providerUid != Provider.uid(NovaService.this, Provider.RELAY)) {
                retry("Provider changed");
                return;
            }
            current = new IBridgeCallback.Stub() {
                @Override public void onServiceConnected(ComponentName source, IBinder handle) {
                    if (Binder.getCallingUid() != providerUid || handle == null) return;
                    main.post(() -> {
                        if (bridge != Bridge.this || current != this) return;
                        main.removeCallbacks(waiting);
                        main.removeCallbacks(stable);
                        Provider.report("Overlay connected");
                        session.connected(ILauncherOverlay.Stub.asInterface(handle));
                        if (session.isConnected()) main.postDelayed(stable, 15000);
                    });
                }
                @Override public void onServiceDisconnected(ComponentName source) {
                    if (Binder.getCallingUid() != providerUid) return;
                    main.post(() -> {
                        if (bridge != Bridge.this || current != this) return;
                        session.disconnected();
                        Provider.report("Waiting for Relay to reconnect");
                    });
                }
            };
            try {
                IBridge.Stub.asInterface(binder).bindService(current, BIND_AUTO_CREATE);
                Provider.report("Relay bound · waiting for overlay");
                main.removeCallbacks(waiting);
                main.postDelayed(waiting, 12000);
            } catch (RemoteException | SecurityException e) {
                retry("Relay request failed");
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            if (bridge != this) return;
            current = null;
            session.disconnected();
            Provider.report("Waiting for Android to restart Relay");
        }

        @Override public void onBindingDied(ComponentName name) {
            if (bridge == this) retry("Relay binding died");
        }

        @Override public void onNullBinding(ComponentName name) {
            if (bridge == this) retry("Empty Relay binding");
        }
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
