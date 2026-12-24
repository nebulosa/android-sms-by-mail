package io.nebulosa.smsbymail.core;

import java.util.List;

/** How the app is doing, in one word: the strip on top of the main screen. */
public enum Health {
    NO_SMS(Tone.BAD),
    NO_PHONE(Tone.BAD),
    UNREADABLE(Tone.BAD),
    NO_ACCOUNT(Tone.BAD),
    /** The mail server does not take the user or the password. */
    LOGIN(Tone.BAD),
    NO_SIM(Tone.BAD),
    /** The phone has no network. */
    OFFLINE(Tone.WARN),
    /** There is network, but the mail server does not answer. */
    SERVER(Tone.WARN),
    /** The server works and said no to one mail. */
    REFUSED(Tone.WARN),
    /** An SMS came to the phone and the app was not told. */
    BLOCKED(Tone.WARN),
    /** No SMS ever reached the app through one of the SIMs that are on. */
    UNPROVED(Tone.WARN),
    /** It sends, but Android may stop it: something is still to be allowed. */
    UNFINISHED(Tone.WARN),
    FINE(Tone.OK);

    /** BAD: nothing goes out until a person acts. WARN: late, or it may be. */
    public enum Tone { OK, WARN, BAD }

    public final Tone tone;

    Health(Tone tone) {
        this.tone = tone;
    }

    /**
     * What stops everything comes before what only delays it.
     *
     * @param config null when the settings cannot be read
     * @param sims the ones in the phone now
     * @param refused whether a server said no to one of the messages that wait
     * @param allowed whether Android lets it work in the background for as long as it is needed
     */
    public static Health of(boolean sms, boolean phone, Config config, List<Sim> sims, Stats stats,
            int waiting, boolean refused, boolean online, boolean allowed) {
        if (!sms) {
            return NO_SMS;
        }
        if (!phone) {
            return NO_PHONE;
        }
        if (config == null) {
            return UNREADABLE;
        }
        if (!config.canSend()) {
            return NO_ACCOUNT;
        }
        if (stats.get(Stats.LOGIN_REFUSED) == 1) {
            return LOGIN;
        }
        if (Router.on(sims, config.rules) == 0) {
            return NO_SIM;
        }
        if (waiting > 0 && !online) {
            return OFFLINE;
        }
        if (waiting > 0 && stats.get(Stats.FAILED_SESSIONS) > 0) {
            return SERVER;
        }
        if (refused) {
            return REFUSED;
        }
        Sim doubtful = Arrivals.doubtful(stats, sims, config.rules);
        if (doubtful != null) {
            return Arrivals.of(stats, doubtful.subId) == Arrivals.Proof.BLOCKED
                    ? BLOCKED : UNPROVED;
        }
        return allowed ? FINE : UNFINISHED;
    }
}
