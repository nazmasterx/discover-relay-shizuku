package dev.novaclient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Standalone JVM tests. Does not need an Android runtime or test framework. */
public final class SessionTest {
    private final List<Exception> errors = new ArrayList<>();
    private final OverlaySession<List<String>> session = new OverlaySession<>(errors::add);
    private final List<String> first = new ArrayList<>();
    private final List<String> second = new ArrayList<>();

    public static void main(String[] args) {
        new SessionTest().replayLatestStateOnly();
        new SessionTest().connectBeforeAttach();
        new SessionTest().forgetOldWindow();
        new SessionTest().failedAttachStopsReplay();
        new SessionTest().failedGestureIsNotRetried();
        new SessionTest().failedRemovalCannotResurrectWindow();
        new SessionTest().cycleWindows();
        new SessionTest().rapidReconnect();
        System.out.println("8 OverlaySession tests passed");
    }

    private void replayLatestStateOnly() {
        session.attach(log("old"));
        session.activity(log("paused"));
        session.attach(log("new"));
        session.gesture(log("early"));
        session.activity(log("resumed"));
        session.connected(first);
        session.connected(first);
        session.gesture(log("swipe"));
        session.activity(log("paused"));
        session.disconnected();
        session.gesture(log("orphan"));
        session.connected(second);
        expect(first, "new", "resumed", "swipe", "paused");
        expect(second, "new", "paused");
        check(session.isConnected() && errors.isEmpty());
    }

    private void connectBeforeAttach() {
        session.connected(first);
        session.gesture(log("early"));
        session.activity(log("started"));
        expect(first);
        session.attach(log("window"));
        session.gesture(log("scroll"));
        session.detach(log("detach"));
        session.gesture(log("late"));
        session.attach(log("next"));
        expect(first, "window", "started", "scroll", "detach", "next");
        check(session.isConnected() && errors.isEmpty());
    }

    private void forgetOldWindow() {
        session.attach(log("old"));
        session.activity(log("started"));
        session.detach(log("detach"));
        session.connected(first);
        session.attach(log("new"));
        session.activity(log("resumed"));
        session.clear();
        check(!session.isConnected());
        session.connected(second);
        expect(first, "new", "resumed");
        expect(second);
    }

    private void failedAttachStopsReplay() {
        Exception failure = new Exception("attach");
        session.attach(target -> {
            if (target == first) throw failure;
            target.add("window");
        });
        session.activity(log("started"));
        session.connected(first);
        expectFailure(failure);
        expect(first);
        session.connected(second);
        expect(second, "window", "started");
    }

    private void failedGestureIsNotRetried() {
        Exception failure = new Exception("gesture");
        session.connected(first);
        session.attach(log("window"));
        session.gesture(target -> { throw failure; });
        expectFailure(failure);
        session.activity(log("paused"));
        session.connected(second);
        expect(second, "window", "paused");
        check(session.isConnected() && errors.size() == 1);
    }

    private void failedRemovalCannotResurrectWindow() {
        Exception failure = new Exception("detach");
        session.connected(first);
        session.attach(log("window"));
        session.activity(log("started"));
        session.detach(target -> { throw failure; });
        expectFailure(failure);
        session.connected(second);
        expect(second);
    }

    private void cycleWindows() {
        for (int i = 0; i < 20; ++i) {
            session.attach(log("window-" + i));
            session.activity(log("resumed"));
            session.connected(first);
            session.connected(first);
            session.gesture(log("swipe"));
            session.detach(log("detach"));
            session.clear();
            session.gesture(log("stale"));
            expect(first, "window-" + i, "resumed", "swipe", "detach");
            first.clear();
        }
        check(errors.isEmpty());
    }

    private void rapidReconnect() {
        session.attach(log("portrait"));
        session.connected(first);
        session.disconnected();
        session.gesture(log("swipe"));
        session.detach(log("detach"));
        session.attach(log("landscape"));
        session.activity(log("resumed"));
        session.connected(second);
        session.disconnected();
        session.clear();
        session.connected(first);
        expect(first, "portrait");
        expect(second, "landscape", "resumed");
        check(errors.isEmpty());
    }

    private void expectFailure(Exception failure) {
        check(!session.isConnected() && errors.size() == 1 && errors.get(0) == failure);
    }

    private static OverlaySession.Call<List<String>> log(String event) {
        return target -> target.add(event);
    }

    private static void expect(List<String> actual, String... events) {
        if (!actual.equals(Arrays.asList(events))) {
            throw new AssertionError("Expected " + Arrays.toString(events) + ", received " + actual);
        }
    }

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }
}
