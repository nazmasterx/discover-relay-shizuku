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

    void begin(boolean open, long timeMillis) {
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
                projection = Math.max(-0.42f, Math.min(0.42f, velocity * 100f));
            }
            break;
        }
        // Inside the central 10% band, favour the page that was already visible.
        return startedOpen ? position + projection > 0.45f : position + projection >= 0.55f;
    }

    static int duration(float distance) {
        if (Float.isNaN(distance) || distance == 0f) return 0;
        float travel = Math.min(1f, Math.abs(distance));
        return 80 + Math.round(180f * (float) Math.sqrt(travel));
    }
}
