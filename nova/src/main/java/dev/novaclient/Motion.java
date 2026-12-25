package dev.novaclient;

/** One horizontal drag. Progress is absolute, from closed (0) to open (1). */
final class Motion {
    // Keep samples for a short flick at high refresh rates, without allocating per frame.
    private static final int SAMPLES = 16;
    private static final int WINDOW_MS = 80;
    private final long[] times = new long[SAMPLES];
    private final float[] positions = new float[SAMPLES];
    private int last, count;
    private boolean startedOpen;
    private float speed;

    void begin(boolean open, long timeMillis) {
        speed = 0;
        startedOpen = open;
        count = 1;
        last = 0;
        times[0] = timeMillis;
        positions[0] = open ? 1f : 0f;
    }

    float move(float absoluteProgress, long timeMillis) {
        if (!Float.isFinite(absoluteProgress)) return positions[last];
        // Coalesce events delivered together. A non-monotonic clock cannot add velocity.
        if (timeMillis > times[last]) {
            last = (last + 1) % SAMPLES;
            count = Math.min(count + 1, SAMPLES);
            times[last] = timeMillis;
        }
        positions[last] = Math.max(0f, Math.min(1f, absoluteProgress));
        return positions[last];
    }

    boolean finish(long timeMillis, boolean cancelled) {
        speed = 0;
        if (cancelled) return startedOpen;
        long now = Math.max(timeMillis, times[last]);
        float position = positions[last];
        float projection = 0f;
        // Project the recent trend by 100 ms. Holding still cancels the flick.
        // Cap its influence so a small twitch cannot switch pages.
        for (int i = count - 1; i > 0; i--) {
            int index = (last + SAMPLES - i) % SAMPLES;
            long age = now - times[index];
            if (age < 0 || age > WINDOW_MS) continue;
            float velocity = (position - positions[index]) / Math.max(18L, age);
            if (Math.abs(velocity) >= 0.00065f) {
                speed = velocity;
                projection = Math.max(-0.42f, Math.min(0.42f, velocity * 100f));
            }
            break;
        }
        // Inside the central 10% band, favour the page that was already visible.
        return startedOpen ? position + projection > 0.45f : position + projection >= 0.55f;
    }

    // Duration is a function of remaining travel and release velocity. Keeping
    // the normalised initial slope in [0,3] prevents overshoot and bounce.
    int settleMillis(float remaining, boolean useVelocity) {
        if (!Float.isFinite(remaining) || remaining == 0) return 0;
        float distance = Math.min(1f,Math.abs(remaining));
        float rest = 60f + 154f*(float)Math.sqrt(distance);
        if (useVelocity && speed*remaining > 0)
            rest = Math.min(rest, Math.max(56f, 2.25f*distance/Math.abs(speed)));
        return Math.round(rest);
    }

    float slope(float remaining, int ms, boolean useVelocity) {
        if (!useVelocity || remaining == 0 || !Float.isFinite(remaining)) return 2.25f;
        if (speed*remaining <= 0) return 0;
        return Math.min(3f, ms*speed/remaining);
    }

    static float advance(float fraction, float initialSlope) {
        if (fraction >= 1f) return 1f;
        if (fraction <= 0f) return 0f;
        float r = 1f-fraction;
        return fraction*fraction*(3f-2f*fraction)+initialSlope*fraction*r*r;
    }

    static int duration(float distance) {
        if (Float.isNaN(distance) || distance == 0f) return 0;
        float travel = Math.min(1f, Math.abs(distance));
        return 80 + Math.round(180f * (float) Math.sqrt(travel));
    }
}
