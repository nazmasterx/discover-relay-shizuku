package dev.novaclient;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.view.WindowManager.LayoutParams;
import com.google.android.libraries.launcherclient.ILauncherOverlay;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;

/** The Google provider owns rendering and calls back to Nova directly. */
public class NovaService extends Service {
    private final OverlaySession<ILauncherOverlay> session =
            new OverlaySession<>(error -> failed("Overlay stopped responding"));
    private Endpoint endpoint;
    private NativeLink link;
    private ILauncherOverlayCallback callback;
    private IBinder.DeathRecipient death;
    private int bindings;
    private volatile boolean unavailable;
    // Android pools Messages. Keep each finger position ordered with start/end
    // on the same looper, without an extra frame clock or a second animation.
    private final Handler main = new Handler(Looper.getMainLooper(), msg -> {
        if (endpoint == msg.obj && callback != null) {
            float progress = Float.intBitsToFloat(msg.arg1);
            session.gesture(o -> o.onScroll(progress));
        }
        return true;
    });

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
        reset();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void reset() {
        endpoint = null;
        bindings = 0;
        detach(false);
        session.clear();
        if (link != null) link.close();
        link = null;
        Provider.novaActive = false;
        unavailable = false;
    }

    private void failed(String reason) {
        unavailable = true;
        session.clear();
        if (link != null) link.close();
        link = null;
        Provider.novaActive = false;
        notifyUnavailable(callback);
        releaseCallback();
        Provider.report(reason);
    }

    private void notifyUnavailable(ILauncherOverlayCallback cb) {
        if (cb == null) return;
        try { cb.overlayStatusChanged(0); }
        catch (RemoteException | RuntimeException ignored) { }
    }

    private void releaseCallback() {
        if (callback != null && death != null) {
            try { callback.asBinder().unlinkToDeath(death, 0); }
            catch (java.util.NoSuchElementException ignored) { }
        }
        callback = null;
        death = null;
    }

    private void detach(boolean changing) {
        releaseCallback();
        session.detach(o -> o.windowDetached(changing));
        if (!unavailable) Provider.report("Nova window detached");
    }

    private void attach(ILauncherOverlayCallback cb, OverlaySession.Call<ILauncherOverlay> call) {
        if (unavailable) { notifyUnavailable(cb); return; }
        if (callback != null && callback.asBinder() != cb.asBinder()) detach(false);
        if (unavailable) { notifyUnavailable(cb); return; }
        if (callback == null) {
            callback = cb;
            death = () -> main.post(() -> { if (callback == cb) detach(false); });
            try { cb.asBinder().linkToDeath(death, 0); }
            catch (RemoteException e) { releaseCallback(); return; }
        }
        session.attach(o -> {
            call.deliver(o);
            Provider.report("Nova window sent to Google");
        });
        if (link != null || unavailable) return;
        Provider.report("Nova connected · requesting panel");
        link = new NativeLink(this, new NativeLink.Listener() {
            @Override public void connected(ILauncherOverlay overlay) {
                Provider.report("Native service connected");
                session.connected(overlay);
            }
            @Override public void ended(String reason) { failed(reason); }
        });
        Provider.novaActive = true;
        link.start();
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
                event.run();
            });
        }

        @Override public void windowAttached(LayoutParams lp, ILauncherOverlayCallback cb, int flags) {
            if (lp == null || cb == null) return;
            submit(() -> {
                attach(cb, o -> o.windowAttached(lp, cb, flags));
            });
        }

        @Override public void windowAttached2(Bundle bundle, ILauncherOverlayCallback cb) {
            if (bundle == null || cb == null) return;
            submit(() -> {
                attach(cb, o -> o.windowAttached2(bundle, cb));
            });
        }

        @Override public void windowDetached(boolean changing) {
            submit(() -> detach(changing));
        }

        @Override public void onPause() { submit(() -> session.activity(ILauncherOverlay::onPause)); }
        @Override public void onResume() { submit(() -> session.activity(ILauncherOverlay::onResume)); }
        @Override public void setActivityState(int state) {
            submit(() -> session.activity(o -> o.setActivityState(state)));
        }
        @Override public void startScroll() {
            submit(() -> {
                if (session.isConnected()) Provider.swipes++;
                session.gesture(ILauncherOverlay::startScroll);
            });
        }
        @Override public void onScroll(float p) {
            if (Float.isFinite(p))
                main.obtainMessage(1, Float.floatToRawIntBits(p), 0, this).sendToTarget();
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
        @Override public boolean hasOverlayContent() { return !unavailable; }
        @Override public void requestVoiceDetection(boolean start) {}
        @Override public String getVoiceSearchLanguage() { return ""; }
        @Override public boolean isVoiceDetectionRunning() { return false; }
        @Override public void unusedMethod() {}
        @Override public boolean startSearch(byte[] data, Bundle bundle) { return false; }
    }
}
