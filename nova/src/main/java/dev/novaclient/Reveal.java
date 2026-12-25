package dev.novaclient;

/** Time-based opacity of the whole preview after launching the stock Google task. */
enum Reveal {
    QUICK(24,72), STANDARD(84,96), LONGER(150,108), STILL(52,0);

    final int holdMs, fadeMs, deadlineMs;

    Reveal(int hold, int fade) {
        holdMs=hold;
        fadeMs=fade;
        deadlineMs=hold+fade+32;
    }

    static Reveal choose(int setting, boolean animations) {
        if (!animations) return STILL;
        return setting==0 ? QUICK : setting==2 ? LONGER : STANDARD;
    }

    float opacity(long elapsedNanos) {
        long fadeTime = elapsedNanos - holdMs * 1_000_000L;
        if (fadeTime < 0) return 1f;
        if (fadeTime >= fadeMs * 1_000_000L) return 0f;
        // Smoothstep on time, independent of distance, refresh rate or skipped frames.
        double t = (double)fadeTime / (fadeMs * 1_000_000L);
        return (float)((1d - t)*(1d - t)*(1d + 2d*t));
    }
}
