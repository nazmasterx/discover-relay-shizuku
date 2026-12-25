package dev.novaclient;

import android.app.Activity;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.view.WindowManager;
import com.google.android.libraries.launcherclient.ILauncherOverlay;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;
import java.util.function.Consumer;

/** Real client connection hosted only on our foreground test window. */
final class PanelCheck {
    private final Activity owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Consumer<Finding> listener;
    private final NativeLink link;
    private ILauncherOverlay panel;
    private boolean closed, ready, preview;
    private final Runnable deadline = () -> end("No panel response");

    PanelCheck(Activity owner, Consumer<Finding> listener) {
        this.owner = owner;
        this.listener = listener;
        link = new NativeLink(owner, new NativeLink.Listener() {
            public void connected(ILauncherOverlay overlay) { attach(overlay); }
            public void ended(String message) { end(message); }
        });
    }

    void start() { link.start(); }

    private void attach(ILauncherOverlay target) {
        if (closed) return;
        if (!owner.getWindow().getDecorView().isAttachedToWindow()
                || !(owner.getWindow().getDecorView().getLayoutParams() instanceof WindowManager.LayoutParams lp)) {
            end("Test window unavailable");
            return;
        }
        panel = target;
        int uid = Provider.uid(owner, Provider.GOOGLE);
        ILauncherOverlayCallback cb = new ILauncherOverlayCallback.Stub() {
            @Override public void overlayStatusChanged(int status) {
                if (uid < 0 || Binder.getCallingUid() != uid) return;
                main.post(() -> {
                    if (closed) return;
                    if ((status & 1) != 0 && !ready) {
                        ready = true;
                        main.removeCallbacks(deadline);
                        listener.accept(Finding.google("Native panel attached"));
                    } else if ((status & 1) == 0 && ready) end("Google detached the panel");
                });
            }
            @Override public void overlayScrollChanged(float value) {
                if (uid < 0 || Binder.getCallingUid() != uid || !Float.isFinite(value) || value <= 0) return;
                main.post(() -> {
                    if (closed || !preview) return;
                    preview = false;
                    main.removeCallbacks(noMotion);
                    listener.accept(new Finding("Google Discover", "Moved", "Google reported movement in its native panel.",
                        "Only visible, scrollable stories confirm a working preview. No content was read.", Finding.POSITIVE));
                });
            }
        };
        main.postDelayed(deadline, 7500);
        try {
            if (link.apiVersion() >= 3) {
                Bundle b = new Bundle();
                b.putParcelable("layout_params", lp);
                b.putParcelable("configuration", owner.getResources().getConfiguration());
                b.putInt("client_options", 15);
                target.windowAttached2(b, cb);
            } else target.windowAttached(lp, cb, 15);
            if (link.apiVersion() >= 4) target.setActivityState(3);
            else target.onResume();
        } catch (RemoteException | RuntimeException e) {
            end("Window request failed");
        }
    }

    private final Runnable noMotion = () -> end("Preview movement unconfirmed");
    boolean ready() { return ready && !closed; }

    void preview() {
        if (!ready() || preview) return;
        preview = true;
        main.postDelayed(noMotion, 5500);
        try { panel.openOverlay(1); }
        catch (RemoteException | RuntimeException e) { end("Preview unavailable"); }
    }

    private void end(String reason) {
        if (closed) return;
        close();
        listener.accept(Finding.google(reason));
    }

    void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        if (panel != null) {
            try {
                if (link.apiVersion() >= 4) panel.setActivityState(0);
                else panel.onPause();
                panel.windowDetached(owner.isChangingConfigurations());
            } catch (RemoteException | RuntimeException ignored) { }
            panel = null;
        }
        link.close();
    }
}
