package dev.novaclient;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import com.google.android.libraries.launcherclient.ILauncherOverlay;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** One ordinary Android connection. This client always identifies itself. */
final class NativeLink implements ServiceConnection {
    interface Listener {
        void connected(ILauncherOverlay overlay);
        void ended(String message);
    }

    private static final Executor DESCRIPTORS = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private Listener listener;
    private boolean attempted;
    private int api = 1;
    int apiVersion() { return api; }
    private final Runnable timeout = () -> fail("No reply from Google");
    NativeLink(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void start() {
        if (listener == null || attempted) return;
        if (Provider.uid(context, Provider.GOOGLE) < 0) {
            fail("Google app unavailable");
            return;
        }
        Uri client = new Uri.Builder().scheme("app")
                .encodedAuthority(context.getPackageName() + ":" + Process.myUid())
                .appendQueryParameter("v", "7").appendQueryParameter("cv", "9").build();
        Intent request = new Intent("com.android.launcher3.WINDOW_OVERLAY")
                .setPackage(Provider.GOOGLE).setData(client);
        main.postDelayed(timeout, 6500);
        try {
            attempted = true;
            if (!context.bindService(request, this, Context.BIND_AUTO_CREATE))
                fail("Native service unavailable");
        } catch (SecurityException e) {
            fail("Connection denied by Android");
        } catch (RuntimeException e) {
            fail("Unable to connect");
        }
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (listener == null) return;
        if (!Provider.GOOGLE.equals(name.getPackageName()) || binder == null) {
            fail("Unexpected service response");
            return;
        }
        try {
            android.content.pm.ServiceInfo info = context.getPackageManager().getServiceInfo(
                    name, android.content.pm.PackageManager.GET_META_DATA);
            if (info.metaData != null) api = info.metaData.getInt("service.api.version", 1);
        } catch (android.content.pm.PackageManager.NameNotFoundException | SecurityException ignored) { }
        // Descriptor lookup can involve blocking IPC. Never do it on the UI thread.
        DESCRIPTORS.execute(() -> {
            String type;
            try { type = binder.getInterfaceDescriptor(); }
            catch (RemoteException | RuntimeException error) { type = null; }
            boolean match = ILauncherOverlay.class.getName().equals(type);
            main.post(() -> {
                if (listener == null) return;
                main.removeCallbacks(timeout);
                if (!match) fail("Incompatible overlay interface");
                else listener.connected(ILauncherOverlay.Stub.asInterface(binder));
            });
        });
    }

    @Override public void onNullBinding(ComponentName name) {
        fail("Google declined the connection");
    }
    @Override public void onBindingDied(ComponentName name) { fail("Connection expired"); }
    @Override public void onServiceDisconnected(ComponentName name) { fail("Service disconnected"); }

    private void fail(String message) {
        Listener active = listener;
        close();
        if (active != null) active.ended(message);
    }

    void close() {
        listener = null;
        main.removeCallbacks(timeout);
        if (attempted) {
            attempted = false;
            try { context.unbindService(this); }
            catch (IllegalArgumentException | SecurityException ignored) { }
        }
    }
}
