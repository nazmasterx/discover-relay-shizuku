package dev.novaclient;

import java.util.Objects;
import java.util.function.Consumer;

/** Main-thread lifecycle for a single launcher window and a replaceable feed connection. */
final class OverlaySession<T> {
    interface Call<T> {
        void deliver(T target) throws Exception;
    }

    private final Consumer<Exception> onError;
    private T target;
    private Call<T> attachment;
    private Call<T> activity;

    OverlaySession(Consumer<Exception> onError) {
        this.onError = Objects.requireNonNull(onError);
    }

    void attach(Call<T> attachment) {
        this.attachment = Objects.requireNonNull(attachment);
        replay();
    }

    void detach(Call<T> removal) {
        boolean attached = attachment != null;
        // Forget the old window even if its removal fails and triggers reconnection.
        attachment = null;
        activity = null;
        if (attached) send(removal);
    }

    void activity(Call<T> state) {
        activity = Objects.requireNonNull(state);
        if (attachment != null) send(state);
    }

    void gesture(Call<T> event) {
        if (attachment != null) send(event);
    }

    void connected(T target) {
        if (this.target == Objects.requireNonNull(target)) return;
        this.target = target;
        replay();
    }

    void disconnected() {
        target = null;
    }

    void clear() {
        target = null;
        attachment = null;
        activity = null;
    }

    boolean isConnected() {
        return target != null;
    }

    private void replay() {
        if (attachment != null && send(attachment) && activity != null) send(activity);
    }

    private boolean send(Call<T> call) {
        if (target == null) return false;
        try {
            call.deliver(target);
            return true;
        } catch (Exception failure) {
            disconnected();
            onError.accept(failure);
            return false;
        }
    }
}
