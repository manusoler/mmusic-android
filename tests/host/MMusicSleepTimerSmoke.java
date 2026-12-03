package es.mmusic.android;

public final class MMusicSleepTimerSmoke {
    public static void main(String[] args) {
        SleepTimer timer = new SleepTimer();
        require(!timer.expire(500), "disabled timer");
        timer.set(15, 1_000);
        require(timer.deadline() == 901_000 && timer.remaining(31_000) == 870_000, "elapsed deadline");
        require(SleepTimer.remainingMinutes(timer.deadline(), 61_000) == 14, "minute boundary");
        require(SleepTimer.remainingMinutes(timer.deadline(), 900_999) == 1, "last fraction of a minute");
        require(!timer.expire(900_999) && timer.expire(901_000) && !timer.expire(901_000), "one-shot expiry");

        timer.set(15, 1_000);
        timer.set(30, 2_000);
        require(!timer.expire(901_000) && timer.expire(1_802_000), "replacement supersedes previous deadline");
        timer.set(15, 1_000);
        timer.set(0, 2_000);
        require(!timer.expire(901_000) && timer.remaining(2_000) == 0, "explicit cancellation");

        try {
            timer.set(121, 1_000);
            throw new AssertionError("invalid duration accepted");
        } catch (IllegalArgumentException expected) {}
        System.out.println("OK — sleep timer expiry, replacement, cancellation and remaining time.");
    }

    private static void require(boolean valid, String label) {
        if (!valid) throw new AssertionError(label);
    }
}
