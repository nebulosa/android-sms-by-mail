package io.nebulosa.smsbymail.core;

import java.io.IOException;

/**
 * The first run, one question per screen. Where it is follows from what is already answered, so
 * it goes on at the same place after the app was closed in the middle.
 */
public enum Setup {
    CONSENT(0), SMS(1), PHONE(1), INBOX(1), NOTICES(1), ACCOUNT(2), SIMS(3), TEST(4),
    ARRIVAL(5), DONE(0);

    public static final long STATE_OPEN = 1;
    /** The test mail went out and the person has not said yet whether it came. */
    public static final long STATE_TESTED = 2;
    public static final long STATE_DONE = 3;
    /** The test mail came; what is left is a real SMS. */
    public static final long STATE_MAIL_CAME = 4;

    /** Of five; 0 for the screens that are not counted. */
    public final int step;

    Setup(int step) {
        this.step = step;
    }

    private static boolean complete(Config config) {
        return config == null || config.canSend() && !config.rules.isEmpty();
    }

    /** @param config null when the settings cannot be read, which the main screen deals with */
    public static Setup of(boolean sms, boolean phone, Config config, Stats stats) {
        if (stats.get(Stats.CONSENT_AT) == 0) {
            return CONSENT;
        }
        long state = stats.get(Stats.SETUP);
        // The counters may be lost and the settings not: complete ones are a finished setup.
        if (state == STATE_DONE || state == 0 && complete(config)) {
            return DONE;
        }
        if (!sms) {
            return SMS;
        }
        if (!phone) {
            return PHONE;
        }
        if (stats.get(Stats.INBOX) == 0) {
            return INBOX;
        }
        if (stats.get(Stats.NOTICES) == 0) {
            return NOTICES;
        }
        if (config == null || !config.canSend()) {
            return ACCOUNT;
        }
        if (state == STATE_MAIL_CAME && !config.rules.isEmpty()) {
            return ARRIVAL;
        }
        return state == STATE_TESTED && !config.rules.isEmpty() ? TEST : SIMS;
    }

    /** The person agreed; the questions follow, unless they were all answered before. */
    public static void agreed(Stats stats, Config config, long now) throws IOException {
        stats.set(Stats.SETUP, complete(config) ? STATE_DONE : STATE_OPEN);
        stats.consented(now);
    }

    /** Asks everything again, for settings that were lost. */
    public static void again(Stats stats) throws IOException {
        stats.set(Stats.SETUP, STATE_OPEN);
    }
}
