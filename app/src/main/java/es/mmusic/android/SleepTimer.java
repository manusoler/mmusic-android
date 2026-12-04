package es.mmusic.android;

import java.util.concurrent.TimeUnit;

final class SleepTimer {
    static final int MAX_MINUTES = 120;
    private static final long MINUTE_MS = TimeUnit.MINUTES.toMillis(1);
    private long deadline;

    void set(int minutes, long now) {
        if (minutes < 0 || minutes > MAX_MINUTES) throw new IllegalArgumentException("Invalid timer duration");
        deadline = minutes == 0 ? 0 : now + minutes * MINUTE_MS;
    }

    long deadline() { return deadline; }

    boolean expire(long now) {
        if (deadline == 0 || now < deadline) return false;
        deadline = 0;
        return true;
    }

    long remaining(long now) {
        return Math.max(0, deadline - now);
    }

    static long remainingMinutes(long deadline, long now) {
        long remaining = Math.max(0, deadline - now);
        return (remaining + MINUTE_MS - 1) / MINUTE_MS;
    }

    static long untilMinuteChanges(long deadline, long now) {
        long remaining = deadline - now;
        return remaining <= 0 ? 0 : (remaining - 1) % MINUTE_MS + 1;
    }
}
