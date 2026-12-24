package dev.novaclient;

/** Deterministic, Android-free tests. Run with java dev.novaclient.MotionTest. */
public final class MotionTest {
    public static void main(String[] args) {
        Motion m = new Motion();
        for (boolean open : new boolean[]{false, true}) {
            m.begin(open, 0);
            check(m.finish(0, false) == open, "tap");
            m.move(0.5f, 500);
            check(m.finish(500, false) == open, "midpoint hysteresis");
            m.move(open ? 0.44f : 0.56f, 1000);
            check(m.finish(1000, false) != open, "slow majority drag");
            check(m.finish(1000, true) == open, "cancel restores initial state");

            m.begin(open, 0);
            m.move(open ? 0.93f : 0.07f, 7);
            check(m.finish(9, false) == open, "short twitch");
            m.move(open ? 0.75f : 0.25f, 40);
            check(m.finish(45, false) != open, "fast flick");
            check(m.finish(180, false) == open, "pause before release");

            m.begin(open, 0);
            m.move(open ? 0.13f : 0.87f, 200);
            m.move(open ? 0.38f : 0.62f, 240);
            check(m.finish(245, false) == open, "recent reversal");
        }

        m.begin(false, 9);
        check(m.move(1.2f, 9) == 1f && m.move(-1f, 9) == 0f, "clamped overscroll");
        m.move(0.3f, 12);
        check(m.move(Float.NaN, 16) == 0.3f, "invalid sample");
        check(m.move(Float.NEGATIVE_INFINITY, 17) == 0.3f, "infinite sample");
        m.begin(false, 40);
        m.move(0.3f, 40);
        m.move(0.4f, 39);
        check(!m.finish(39, false), "coalesced events cannot create a flick");
        check(Motion.duration(0) == 0 && Motion.duration(Float.NaN) == 0, "no animation");

        int previous = 0;
        for (int i = 0; i <= 1000; i++) {
            float travel = i / 1000f;
            int duration = Motion.duration(travel);
            check(duration >= previous && duration <= 260, "bounded, monotonic duration");
            check(duration == Motion.duration(-travel), "symmetric duration");
            previous = duration;
            // A held position must settle predictably regardless of stale history.
            boolean open = i % 2 == 0;
            m.begin(open, 0);
            for (int j = 1; j <= 60; j++) {
                float p = m.move((i * 37 + j * 53) % 141 / 100f - 0.2f, j * 6L);
                check(p >= 0f && p <= 1f, "bounded motion");
            }
            m.move(travel, 370);
            check(m.finish(500, false) == (open ? travel > 0.45f : travel >= 0.55f),
                "settle after ring buffer wraps");
            check(m.finish(370, true) == open, "cancel from any position");
        }
        check(Motion.duration(9f) == previous, "duration saturation");
        System.out.println("Motion tests passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
