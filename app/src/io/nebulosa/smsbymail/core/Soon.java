package io.nebulosa.smsbymail.core;

/**
 * The second alarm, for a phone whose maker refuses to restart a service: half a minute ahead, and
 * put off again and again by the service while it lives. So it only rings when the process was
 * ended, by a phone short of memory say, and the app is back in seconds and not with the alarm of
 * every five minutes. It never wakes a phone that sleeps, and the service's own clock stands still
 * there: asleep it costs nothing, and the other alarm is the one that counts.
 */
public final class Soon {
    public static final long AHEAD_MS = 30 * 1000L;
    /** Well before it rings: a busy phone runs late. */
    public static final long EVERY_MS = 20 * 1000L;

    /** The alarm, set in place of the one before. */
    public interface Alarm {
        void in(long ms);

        void cancel();
    }

    private final Alarm alarm;

    public Soon(Alarm alarm) {
        this.alarm = alarm;
    }

    /**
     * Whether there is to be one.
     *
     * @param refused the maker lets nothing else restart the service
     * @param exact Android gives the app the exact time; rounded, it would ring after the other one
     * @param on the person has the app switched on
     */
    public static boolean wanted(boolean refused, boolean exact, boolean on) {
        return refused && exact && on;
    }

    /** The service lives. Returns in how long it has to say so again, or 0 for never. */
    public long beat(boolean wanted) {
        if (!wanted) {
            alarm.cancel();
            return 0;
        }
        alarm.in(AHEAD_MS);
        return EVERY_MS;
    }

    /** The service was stopped, not killed. */
    public void end() {
        alarm.cancel();
    }
}
